package com.asdrucorp.intellip.language.symbol;

import com.asdrucorp.intellip.language.DataPackLayout;
import com.asdrucorp.intellip.language.RegistryData;
import com.asdrucorp.intellip.language.argument.Readers;
import com.asdrucorp.intellip.language.argument.ResourceArgument;
import com.asdrucorp.intellip.language.argument.SnbtArgument;
import com.asdrucorp.intellip.language.nbt.NbtCompletion;
import com.asdrucorp.intellip.language.snbt.SnbtDocument;
import com.asdrucorp.intellip.language.snbt.SnbtNode;
import com.mojang.brigadier.arguments.ArgumentType;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * Finds the scoreboard objectives, entity tags, storages, storage paths, macro arguments, teams, boss bars, stopwatches,
 * random sequences, attribute modifiers, jigsaw names and sound events a parsed command line names.
 * Works on the nodes Brigadier parsed, so a word is an objective only where the game's grammar reads one:
 *
 * <ul>
 *   <li>objectives: every {@code minecraft:objective} argument, the new name of {@code scoreboard objectives add}
 *       (a definition), and the keys of a selector's {@code scores={…}};</li>
 *   <li>tags: the name of {@code tag <targets> add|remove} ({@code add} defines it) and a selector's {@code tag=};</li>
 *   <li>teams, boss bars, stopwatches, random sequences, attribute modifiers, jigsaw names, sound events: the argument
 *       of their command that names one ({@link #named}); a selector's {@code team=};</li>
 *   <li>storages: the id after a {@code storage} literal, a definition where it is the {@code target} of
 *       {@code data modify|merge} or {@code execute store}; the path after it and the keys of a compound written to it
 *       are its storage paths;</li>
 *   <li>macro arguments: the keys of the inline compound of {@code function <id> {…}}.</li>
 * </ul>
 *
 * {@code $(name)} in macro lines is found lexically ({@link #macroParameters}), as macro lines are not parsed.
 */
public final class SymbolCollector {

    /** The data pack kind whose files define time markers, and the key holding them. */
    public static final String TIMELINE = "minecraft:timeline";
    public static final String TIME_MARKERS = "time_markers";

    private static final Set<String> WRITES = Set.of("modify", "merge", "store");
    private static final Set<String> VALUE_MODES = Set.of("set", "merge", "append", "prepend", "insert");
    private static final int MAX_DEPTH = 16;

    /**
     * One parsed node of a command: a literal ({@code literal} non-null) or an argument with its name in the tree, parser
     * id and type. Offsets are those of the line.
     */
    public record Node(String literal, String name, String parser, ArgumentType<?> type, int start, int end) {

        public static Node literal(String literal, int start, int end) {
            return new Node(literal, null, null, null, start, end);
        }

        public static Node argument(String name, String parser, ArgumentType<?> type, int start, int end) {
            return new Node(null, name, parser, type, start, end);
        }

        boolean isLiteral(String text) {
            return text.equals(literal);
        }
    }

    private SymbolCollector() {
    }

    /**
     * The symbols {@code line} names.
     *
     * @param segments the parsed nodes, one list per command context ({@code execute} sub commands and {@code run} start a
     *                 new one)
     */
    public static List<SymbolUse> collect(String line, List<List<Node>> segments) {
        List<SymbolUse> uses = new ArrayList<>();
        for (List<Node> segment : segments) {
            collectSegment(line, segment, uses);
        }
        return List.copyOf(uses);
    }

    private static void collectSegment(String line, List<Node> nodes, List<SymbolUse> uses) {
        boolean writes = nodes.stream().anyMatch(node -> node.literal() != null && WRITES.contains(node.literal()));
        String storage = null;
        boolean storageWritten = false;
        String path = null;
        String entityPath = null;
        for (int i = 0; i < nodes.size(); i++) {
            Node node = nodes.get(i);
            if (node.literal() != null) {
                continue;
            }
            Node previous = i > 0 ? nodes.get(i - 1) : null;
            String text = line.substring(node.start(), node.end());
            String parser = node.parser() == null ? "" : node.parser();
            if (previous != null && previous.isLiteral("storage")) {
                storage = RegistryData.normalize(text);
                storageWritten = writes && "target".equals(node.name());
                path = null;
                uses.add(new SymbolUse(SymbolKey.of(SymbolKind.STORAGE, storage), node.start(), node.end(), storageWritten));
                continue;
            }
            Named named = named(nodes.subList(0, i), node.name(), parser);
            if (named != null) {
                String name = named.namespaced() ? RegistryData.normalize(text) : text;
                uses.add(new SymbolUse(SymbolKey.of(named.kind(), name), node.start(), node.end(), named.definition()));
                continue;
            }
            switch (parser) {
                case "minecraft:objective" -> uses.add(use(SymbolKind.OBJECTIVE, text, node, false));
                case "minecraft:entity", "minecraft:score_holder", "minecraft:game_profile" ->
                        selector(line, node.start(), node.end(), uses);
                case "brigadier:string" -> {
                    if ("objective".equals(node.name()) && i >= 2 && previous != null && previous.isLiteral("add")
                            && nodes.get(i - 2).isLiteral("objectives")) {
                        uses.add(use(SymbolKind.OBJECTIVE, text, node, true));
                    } else if ("name".equals(node.name()) && previous != null
                            && (previous.isLiteral("add") || previous.isLiteral("remove"))
                            && nodes.getFirst().isLiteral("tag")) {
                        uses.add(use(SymbolKind.TAG, text, node, previous.isLiteral("add")));
                    }
                }
                case "minecraft:component", "minecraft:style" -> {
                    if (node.type() instanceof SnbtArgument snbt) {
                        uses.addAll(snbt.symbols(line, node.start(), node.end()));
                    }
                }
                case "minecraft:nbt_path" -> {
                    if (storage == null) {
                        entityPath = text;
                    } else if (previous != null && previous.literal() == null
                            && previous.end() <= node.start() && path == null) {
                        path = chain("", NbtCompletion.pathKeys(text));
                        if (!path.isEmpty()) {
                            uses.add(new SymbolUse(new SymbolKey(SymbolKind.STORAGE_PATH, storage, path), node.start(),
                                    node.end(), storageWritten));
                        }
                    }
                }
                case "minecraft:nbt_compound_tag", "minecraft:nbt_tag" -> {
                    if (previous != null && previous.type() instanceof ResourceArgument resource
                            && DataPackLayout.FUNCTION.equals(resource.resourceKind())) {
                        String function = line.substring(previous.start(), previous.end());
                        if (!function.startsWith("#")) {
                            macroArguments(line, node, RegistryData.normalize(function), uses);
                        }
                    } else if (storage != null && storageWritten) {
                        boolean merge = previous != null && previous.literal() == null && path == null;
                        boolean value = path != null && i >= 2 && previous != null && previous.isLiteral("value")
                                && nodes.subList(0, i).stream().anyMatch(n -> n.literal() != null
                                && VALUE_MODES.contains(n.literal()));
                        if (merge || value) {
                            storageValue(line, node, storage, merge ? "" : path, uses);
                        }
                    } else if (storage == null) {
                        SnbtDocument document = SnbtDocument.parse(line, node.start(), node.end());
                        if (document.root() != null) {
                            boolean tagsValue = "Tags".equals(entityPath) && previous != null && previous.isLiteral("value");
                            entityTags(document.root(), tagsValue, uses, 0);
                        }
                    }
                }
                default -> {
                }
            }
        }
    }

    /**
     * What an argument completes from the project's symbols.
     *
     * @param undefinedOnly only the names used but never defined: the new objective of {@code scoreboard objectives add}
     */
    public record Completion(SymbolKind kind, boolean undefinedOnly) {
    }

    /**
     * Which of the project's names the argument {@code name} (parser {@code parser}) takes after {@code before}, the nodes
     * of its command context already parsed; null for none.
     */
    public static Completion completes(List<Node> before, String name, String parser) {
        Node previous = before.isEmpty() ? null : before.getLast();
        if (previous != null && previous.isLiteral("storage")) {
            return new Completion(SymbolKind.STORAGE, false);
        }
        Named named = named(before, name, parser);
        if (named != null) {
            return new Completion(named.kind(), named.undefinedOnly());
        }
        if ("minecraft:objective".equals(parser)) {
            return new Completion(SymbolKind.OBJECTIVE, false);
        }
        if (!"brigadier:string".equals(parser) || previous == null) {
            return null;
        }
        if ("objective".equals(name) && previous.isLiteral("add") && before.size() >= 2
                && before.get(before.size() - 2).isLiteral("objectives")) {
            return new Completion(SymbolKind.OBJECTIVE, true);
        }
        if ("name".equals(name) && (previous.isLiteral("add") || previous.isLiteral("remove"))
                && before.getFirst().isLiteral("tag")) {
            return new Completion(SymbolKind.TAG, false);
        }
        return null;
    }

    /**
     * A name of the world the grammar reads at an argument: teams, boss bars, stopwatches, random sequences, attribute
     * modifiers, jigsaw names and sound events.
     *
     * @param definition    whether the argument creates it ({@code team add}, {@code bossbar add}, {@code stopwatch create},
     *                      {@code attribute … modifier add})
     * @param undefinedOnly whether completion offers only names used but never created (creating one twice fails)
     * @param namespaced    whether the name is an id ({@code minecraft:} when written without a namespace)
     */
    private record Named(SymbolKind kind, boolean definition, boolean undefinedOnly, boolean namespaced) {
    }

    /** The name the argument {@code name} (parser {@code parser}) reads after {@code before}; null for none of these. */
    private static Named named(List<Node> before, String name, String parser) {
        if (before.isEmpty() || parser == null) {
            return null;
        }
        Node first = before.getFirst();
        Node previous = before.getLast();
        switch (parser) {
            case "minecraft:team" -> {
                return new Named(SymbolKind.TEAM, false, false, false);
            }
            case "brigadier:string" -> {
                boolean add = "team".equals(name) && first.isLiteral("team") && previous.isLiteral("add");
                return add ? new Named(SymbolKind.TEAM, true, true, false) : null;
            }
            case "minecraft:resource_location" -> {
                if ("id".equals(name) && (previous.isLiteral("bossbar") || first.isLiteral("bossbar"))) {
                    boolean add = previous.isLiteral("add");
                    return new Named(SymbolKind.BOSSBAR, add, add, true);
                }
                if ("id".equals(name) && (previous.isLiteral("stopwatch") || first.isLiteral("stopwatch"))) {
                    boolean create = previous.isLiteral("create");
                    return new Named(SymbolKind.STOPWATCH, create, create, true);
                }
                if ("sequence".equals(name) && first.isLiteral("random")) {
                    return new Named(SymbolKind.RANDOM_SEQUENCE, false, false, true);
                }
                if ("id".equals(name) && first.isLiteral("attribute")
                        && before.stream().anyMatch(node -> node.isLiteral("modifier"))) {
                    return new Named(SymbolKind.ATTRIBUTE_MODIFIER, previous.isLiteral("add"), false, true);
                }
                if ("target".equals(name) && first.isLiteral("place")
                        && before.stream().anyMatch(node -> node.isLiteral("jigsaw"))) {
                    return new Named(SymbolKind.JIGSAW, false, false, true);
                }
                if ("timemarker".equals(name) && first.isLiteral("time")) {
                    return new Named(SymbolKind.TIME_MARKER, false, false, true);
                }
                if ("sound".equals(name) && (first.isLiteral("playsound") || first.isLiteral("stopsound"))) {
                    return new Named(SymbolKind.SOUND, false, false, true);
                }
                return null;
            }
            default -> {
                return null;
            }
        }
    }

    private static SymbolUse use(SymbolKind kind, String name, Node node, boolean definition) {
        return new SymbolUse(SymbolKey.of(kind, name), node.start(), node.end(), definition);
    }

    /** {@code tag=} and the keys of {@code scores={…}} in a selector's options. */
    private static void selector(String line, int start, int end, List<SymbolUse> uses) {
        if (end - start < 3 || line.charAt(start) != '@' || line.charAt(start + 2) != '[') {
            return;
        }
        int close = Readers.findGroupEnd(line, start + 2, end);
        int limit = close < 0 ? end : close - 1;
        for (int[] option : split(line, start + 3, limit)) {
            int eq = indexOf(line, '=', option[0], option[1]);
            if (eq < 0) {
                continue;
            }
            String key = line.substring(option[0], eq).trim();
            int valueStart = skipSpaces(line, eq + 1, option[1]);
            int valueEnd = trimEnd(line, valueStart, option[1]);
            if (key.equals("tag") || key.equals("team")) {
                if (valueStart < valueEnd && line.charAt(valueStart) == '!') {
                    valueStart = skipSpaces(line, valueStart + 1, valueEnd);
                }
                if (valueStart < valueEnd) {
                    SymbolKind kind = key.equals("tag") ? SymbolKind.TAG : SymbolKind.TEAM;
                    uses.add(new SymbolUse(SymbolKey.of(kind, line.substring(valueStart, valueEnd)),
                            valueStart, valueEnd, false));
                }
            } else if (key.equals("scores") && valueStart < valueEnd && line.charAt(valueStart) == '{') {
                int scoresEnd = Readers.findGroupEnd(line, valueStart, valueEnd);
                for (int[] score : split(line, valueStart + 1, scoresEnd < 0 ? valueEnd : scoresEnd - 1)) {
                    int scoreEq = indexOf(line, '=', score[0], score[1]);
                    int nameStart = skipSpaces(line, score[0], score[1]);
                    int nameEnd = trimEnd(line, nameStart, scoreEq < 0 ? score[1] : scoreEq);
                    if (scoreEq >= 0 && nameStart < nameEnd) {
                        uses.add(new SymbolUse(SymbolKey.of(SymbolKind.OBJECTIVE, line.substring(nameStart, nameEnd)),
                                nameStart, nameEnd, false));
                    }
                }
            }
        }
    }

    /**
     * Tags an entity gets from its NBT: the strings of every {@code Tags} list ({@code summon … {Tags:["a"]}}, also of
     * passengers), or the value itself when it is set at the path {@code Tags}. They define the tags.
     */
    private static void entityTags(SnbtNode value, boolean isTags, List<SymbolUse> uses, int depth) {
        if (depth > MAX_DEPTH) {
            return;
        }
        switch (value) {
            case SnbtNode.Text text when isTags -> {
                int start = text.quoted() ? text.start() + 1 : text.start();
                int end = text.quoted() ? text.end() - 1 : text.end();
                if (!text.value().isEmpty() && start < end) {
                    uses.add(new SymbolUse(SymbolKey.of(SymbolKind.TAG, text.value()), start, end, true));
                }
            }
            case SnbtNode.ListNode list -> list.elements().forEach(element -> entityTags(element, isTags, uses, depth + 1));
            case SnbtNode.Compound compound -> compound.entries().forEach(entry ->
                    entityTags(entry.value(), entry.key().equals("Tags"), uses, depth + 1));
            default -> {
            }
        }
    }

    /** The top-level keys of {@code function <id> {…}}: arguments of that macro function. */
    private static void macroArguments(String line, Node node, String function, List<SymbolUse> uses) {
        SnbtDocument document = SnbtDocument.parse(line, node.start(), node.end());
        if (document.root() instanceof SnbtNode.Compound compound) {
            for (SnbtNode.Entry entry : compound.entries()) {
                uses.add(new SymbolUse(new SymbolKey(SymbolKind.MACRO, function, entry.key()), entry.keyStart(),
                        entry.keyEnd(), false));
            }
        }
    }

    /** The keys of a value written into a storage, below {@code path}. */
    private static void storageValue(String line, Node node, String storage, String path, List<SymbolUse> uses) {
        SnbtDocument document = SnbtDocument.parse(line, node.start(), node.end());
        if (document.firstProblem() == null && document.root() != null) {
            walk(document.root(), path, storage, uses, 0);
        }
    }

    private static void walk(SnbtNode value, String prefix, String storage, List<SymbolUse> uses, int depth) {
        if (depth > MAX_DEPTH) {
            return;
        }
        switch (value) {
            case SnbtNode.Compound compound -> {
                for (SnbtNode.Entry entry : compound.entries()) {
                    String chain = prefix.isEmpty() ? entry.key() : prefix + "." + entry.key();
                    uses.add(new SymbolUse(new SymbolKey(SymbolKind.STORAGE_PATH, storage, chain), entry.keyStart(),
                            entry.keyEnd(), true));
                    walk(entry.value(), chain, storage, uses, depth + 1);
                }
            }
            case SnbtNode.ListNode list when !prefix.isEmpty() -> {
                for (SnbtNode element : list.elements()) {
                    walk(element, prefix + "[]", storage, uses, depth + 1);
                }
            }
            default -> {
            }
        }
    }

    /** Path keys joined as a storage path: {@code a.b[].c}. */
    static String chain(String prefix, List<String> keys) {
        StringBuilder chain = new StringBuilder(prefix);
        for (String key : keys) {
            if (key == null) {
                if (!chain.isEmpty()) {
                    chain.append("[]");
                }
            } else {
                if (!chain.isEmpty()) {
                    chain.append('.');
                }
                chain.append(key);
            }
        }
        return chain.toString();
    }

    /**
     * {@code $(name)} placeholders of a macro line: parameters the function defines. Their scope is left empty, as the
     * line does not know its function.
     */
    public static List<SymbolUse> macroParameters(String line) {
        List<SymbolUse> uses = new ArrayList<>();
        int i = line.indexOf("$(");
        while (i >= 0) {
            int close = line.indexOf(')', i + 2);
            if (close < 0) {
                break;
            }
            String name = line.substring(i + 2, close);
            if (!name.isEmpty() && name.chars().allMatch(c -> Character.isLetterOrDigit(c) || c == '_')) {
                uses.add(new SymbolUse(new SymbolKey(SymbolKind.MACRO, "", name), i + 2, close, true));
            }
            i = line.indexOf("$(", close + 1);
        }
        return List.copyOf(uses);
    }

    /** Top-level comma-separated parts of {@code line[from, to)}, brackets and quotes respected. */
    private static List<int[]> split(String line, int from, int to) {
        List<int[]> parts = new ArrayList<>();
        int partStart = from;
        int i = from;
        while (i < to) {
            char c = line.charAt(i);
            if (c == '"' || c == '\'') {
                i = Readers.skipQuoted(line, i, to);
                continue;
            }
            if (Readers.isOpenBracket(c)) {
                int groupEnd = Readers.findGroupEnd(line, i, to);
                i = groupEnd < 0 ? to : groupEnd;
                continue;
            }
            if (c == ',') {
                parts.add(new int[]{partStart, i});
                partStart = i + 1;
            }
            i++;
        }
        if (partStart < to) {
            parts.add(new int[]{partStart, to});
        }
        return parts;
    }

    private static int indexOf(String line, char c, int from, int to) {
        for (int i = from; i < to; i++) {
            char at = line.charAt(i);
            if (at == c) {
                return i;
            }
            if (Readers.isOpenBracket(at) || at == '"' || at == '\'') {
                return -1;
            }
        }
        return -1;
    }

    private static int skipSpaces(String line, int from, int to) {
        while (from < to && Readers.isWhitespace(line.charAt(from))) {
            from++;
        }
        return from;
    }

    private static int trimEnd(String line, int from, int to) {
        while (to > from && Readers.isWhitespace(line.charAt(to - 1))) {
            to--;
        }
        return to;
    }
}
