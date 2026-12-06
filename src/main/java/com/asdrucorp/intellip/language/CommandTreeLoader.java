package com.asdrucorp.intellip.language;

import com.asdrucorp.intellip.language.argument.ArgumentTypeFactory;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.brigadier.Command;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.ArgumentType;
import com.mojang.brigadier.builder.ArgumentBuilder;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.tree.CommandNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * Builds a Brigadier {@link CommandDispatcher} from the data generator's {@code reports/commands.json}.
 *
 * <p>The report's redirects are paths from the root. Two quirks matter:
 * <ul>
 *   <li>Redirect targets ({@code execute}, {@code teleport} …) are registered first as empty literals,
 *       so cyclic redirects ({@code execute as <targets> -> execute}) can point at them. Registering
 *       the full node later merges its children into the same instance.</li>
 *   <li>A redirect to the root is not written to the report. A node with no children, no redirect and
 *       no {@code executable} flag ({@code execute run}, {@code return run}) means "redirect to root".</li>
 * </ul>
 */
public final class CommandTreeLoader {

    private static final Logger log = LoggerFactory.getLogger(CommandTreeLoader.class);
    private static final Command<ParseSource> NO_OP = context -> 1;

    private final ArgumentTypeFactory argumentTypes;

    public CommandTreeLoader(ArgumentTypeFactory argumentTypes) {
        this.argumentTypes = argumentTypes;
    }

    public CommandGrammar load(JsonObject report, String description) {
        CommandDispatcher<ParseSource> dispatcher = new CommandDispatcher<>();
        Map<ArgumentType<?>, String> parserIds = new IdentityHashMap<>();
        Set<String> unknownParsers = new TreeSet<>();
        JsonObject children = childrenOf(report);

        Set<String> targets = new LinkedHashSet<>();
        collectRedirectTargets(report, targets);
        Map<String, CommandNode<ParseSource>> preRegistered = new HashMap<>();
        for (String target : targets) {
            if (children.has(target)) {
                preRegistered.put(target, dispatcher.register(LiteralArgumentBuilder.literal(target)));
            } else {
                log.warn("Redirect target '{}' is not a top-level command", target);
            }
        }

        Builder builder = new Builder(dispatcher, preRegistered, parserIds, unknownParsers);
        for (Map.Entry<String, JsonElement> entry : children.entrySet()) {
            JsonObject node = entry.getValue().getAsJsonObject();
            if (preRegistered.containsKey(entry.getKey()) && node.has("redirect")) {
                log.warn("Top-level redirect on redirect target '{}' is not supported", entry.getKey());
            }
            ArgumentBuilder<ParseSource, ?> built = builder.build(entry.getKey(), node);
            if (built instanceof LiteralArgumentBuilder<?> literal) {
                @SuppressWarnings("unchecked")
                LiteralArgumentBuilder<ParseSource> typed = (LiteralArgumentBuilder<ParseSource>) literal;
                dispatcher.register(typed);
            } else {
                log.warn("Top-level node '{}' is not a literal, skipped", entry.getKey());
            }
        }

        if (!unknownParsers.isEmpty()) {
            log.info("Parsers without dedicated support (using fallback): {}", unknownParsers);
        }
        return new CommandGrammar(dispatcher, Collections.unmodifiableMap(parserIds),
                Collections.unmodifiableSet(unknownParsers), description);
    }

    private static void collectRedirectTargets(JsonObject node, Set<String> targets) {
        if (node.has("redirect")) {
            JsonArray path = node.getAsJsonArray("redirect");
            if (path.size() == 1) {
                targets.add(path.get(0).getAsString());
            } else if (path.size() > 1) {
                log.warn("Nested redirect path {} is not supported", path);
            }
        }
        for (Map.Entry<String, JsonElement> child : childrenOf(node).entrySet()) {
            collectRedirectTargets(child.getValue().getAsJsonObject(), targets);
        }
    }

    private static JsonObject childrenOf(JsonObject node) {
        return node.has("children") ? node.getAsJsonObject("children") : new JsonObject();
    }

    private final class Builder {
        private final CommandDispatcher<ParseSource> dispatcher;
        private final Map<String, CommandNode<ParseSource>> preRegistered;
        private final Map<ArgumentType<?>, String> parserIds;
        private final Set<String> unknownParsers;

        Builder(CommandDispatcher<ParseSource> dispatcher, Map<String, CommandNode<ParseSource>> preRegistered,
                Map<ArgumentType<?>, String> parserIds, Set<String> unknownParsers) {
            this.dispatcher = dispatcher;
            this.preRegistered = preRegistered;
            this.parserIds = parserIds;
            this.unknownParsers = unknownParsers;
        }

        ArgumentBuilder<ParseSource, ?> build(String name, JsonObject json) {
            ArgumentBuilder<ParseSource, ?> builder = switch (json.get("type").getAsString()) {
                case "literal" -> LiteralArgumentBuilder.literal(name);
                case "argument" -> {
                    String parser;
                    JsonObject properties;
                    if (json.has("parser")) {
                        parser = json.get("parser").getAsString();
                        properties = json.has("properties") ? json.getAsJsonObject("properties") : null;
                    } else {
                        // 26.4+: {"argument": {"type": "minecraft:integer", "min": 0}}, string kinds got own ids
                        JsonObject argument = json.getAsJsonObject("argument");
                        properties = argument.deepCopy();
                        properties.remove("type");
                        parser = argument.get("type").getAsString();
                        switch (parser) {
                            case "minecraft:bool", "minecraft:integer", "minecraft:long", "minecraft:float",
                                 "minecraft:double" -> parser = "brigadier:" + parser.substring("minecraft:".length());
                            case "minecraft:word", "minecraft:quoted_string", "minecraft:greedy_string" -> {
                                properties.addProperty("type", switch (parser) {
                                    case "minecraft:quoted_string" -> "phrase";
                                    case "minecraft:greedy_string" -> "greedy";
                                    default -> "word";
                                });
                                parser = "brigadier:string";
                            }
                            default -> { }
                        }
                    }
                    ArgumentType<?> type = argumentTypes.create(name, parser, properties);
                    parserIds.put(type, parser);
                    if (!argumentTypes.isKnown(type)) {
                        unknownParsers.add(parser);
                    }
                    yield RequiredArgumentBuilder.argument(name, type);
                }
                default -> throw new IllegalArgumentException("Unexpected node type in " + name + ": " + json.get("type"));
            };

            boolean executable = json.has("executable") && json.get("executable").getAsBoolean();
            if (executable) {
                builder.executes(NO_OP);
            }

            JsonObject children = childrenOf(json);
            if (json.has("redirect")) {
                CommandNode<ParseSource> target = resolve(json.getAsJsonArray("redirect"));
                if (target != null) {
                    builder.redirect(target);
                }
            } else if (children.isEmpty() && !executable) {
                builder.redirect(dispatcher.getRoot());
            }

            for (Map.Entry<String, JsonElement> child : children.entrySet()) {
                builder.then(build(child.getKey(), child.getValue().getAsJsonObject()));
            }
            return builder;
        }

        private CommandNode<ParseSource> resolve(JsonArray path) {
            if (path.isEmpty()) {
                return dispatcher.getRoot();
            }
            return path.size() == 1 ? preRegistered.get(path.get(0).getAsString()) : null;
        }
    }
}
