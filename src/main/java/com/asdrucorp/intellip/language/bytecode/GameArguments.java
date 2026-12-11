package com.asdrucorp.intellip.language.bytecode;

import com.asdrucorp.intellip.language.argument.GameArgumentInfo;
import com.asdrucorp.intellip.language.argument.SelectorOptions;

import java.lang.classfile.MethodModel;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Reads, from the game's code, what each argument parser of {@code commands.json} accepts. The game registers its
 * parsers in {@code ArgumentTypeInfos} ({@code register(registry, "slot_source", SlotSourceArgument.class, …)}), since
 * 26.4 in {@code SerializableArgumentTypes} ({@code Registry.register(registry, "slot_source", SlotSourceArgument.TYPE)});
 * each argument class then says which registry it reads (a registry key passed to a constructor:
 * {@code new ResourceOrIdArgument(context, Registries.SLOT_SOURCE, …)}, also one level down, in the constructor of an
 * object it creates) and what it suggests (the stream handed to {@code SharedSuggestionProvider.suggest}, since 26.4
 * {@code SuggestionContext.suggest}, in {@code listSuggestions}, or the enum given to a
 * {@code StringRepresentableArgument}).
 *
 * <p>Needs a jar with readable class names (Minecraft 26.1 and later ship unobfuscated); older jars give nothing and the
 * IDE keeps its built-in defaults.
 */
public final class GameArguments {

    static final String ARGUMENT_TYPE_INFOS = "net/minecraft/commands/synchronization/ArgumentTypeInfos";
    /** Where 26.4 and later register the parsers. */
    static final String SERIALIZABLE_ARGUMENT_TYPES = "net/minecraft/commands/arguments/SerializableArgumentTypes";
    /** The classes whose static {@code suggest} methods argument types hand their words to, before and since 26.4. */
    private static final Set<String> SUGGESTION_PROVIDERS = Set.of("net/minecraft/commands/SharedSuggestionProvider",
            "net/minecraft/commands/suggestions/SuggestionContext");

    private static final String CODEC_DESCRIPTOR = "Lcom/mojang/serialization/Codec;";

    private GameArguments() {
    }

    /** Every parser the game registers, by parser id ({@code minecraft:entity}, {@code brigadier:bool}). */
    public static Map<String, GameArgumentInfo> read(ClassIndex classes) {
        GameCode code = new GameCode(classes);
        Map<String, String> argumentClasses = new LinkedHashMap<>();
        for (String registrar : List.of(ARGUMENT_TYPE_INFOS, SERIALIZABLE_ARGUMENT_TYPES)) {
            for (MethodModel method : classes.methods(registrar)) {
                for (Value call : classes.facts(registrar, method).calls()) {
                    if (call instanceof Value.Call c) {
                        registration(c.args(), argumentClasses);
                    }
                }
            }
        }
        Map<String, GameArgumentInfo> infos = new LinkedHashMap<>();
        argumentClasses.forEach((parser, argumentClass) -> {
            try {
                infos.put(parser, describe(code, parser, argumentClass));
            } catch (RuntimeException e) {
                infos.put(parser, new GameArgumentInfo(parser, null, List.of()));
            }
        });
        return infos;
    }

    static final String SELECTOR_OPTIONS = "net/minecraft/commands/arguments/selector/options/EntitySelectorOptions";

    /**
     * The options entity selectors take: {@code register("name", modifier, predicate, description)} in
     * {@code EntitySelectorOptions}, each with the registry its modifier reads a key of
     * ({@code ResourceKey.create(Registries.PREDICATE, …)}, {@code TagKey.create(Registries.ENTITY_TYPE, …)}).
     * {@link SelectorOptions#EMPTY} when the class is not there.
     */
    public static SelectorOptions selectorOptions(ClassIndex classes) {
        GameCode code = new GameCode(classes);
        List<String> names = new ArrayList<>();
        Map<String, String> kinds = new LinkedHashMap<>();
        for (MethodModel method : classes.methods(SELECTOR_OPTIONS)) {
            for (Value value : classes.facts(SELECTOR_OPTIONS, method).calls()) {
                if (!(value instanceof Value.Call call) || !call.owner().equals(SELECTOR_OPTIONS)
                        || !call.name().equals("register") || call.args().isEmpty()) {
                    continue;
                }
                String name = Value.string(call.args().getFirst());
                if (name == null || names.contains(name)) {
                    continue;
                }
                names.add(name);
                if (call.args().size() > 1 && call.args().get(1) instanceof Value.Lambda lambda) {
                    try {
                        String registry = registryIn(code, classes.facts(lambda.owner(), lambda.name(),
                                lambda.descriptor()).calls(), 0);
                        if (registry != null) {
                            kinds.put(name, registry);
                        }
                    } catch (RuntimeException e) {
                        // odd code: the option keeps its default kind
                    }
                }
            }
        }
        return names.isEmpty() ? SelectorOptions.EMPTY : SelectorOptions.of(names, kinds, true);
    }

    /** The first registry key ({@code Registries.X}) handed to a call among {@code values}, or null. */
    private static String registryIn(GameCode code, List<Value> values, int depth) {
        if (depth > 4) {
            return null;
        }
        for (Value value : values) {
            if (value instanceof Value.Static(String owner, String _, String descriptor)
                    && owner.endsWith("/Registries") && descriptor.contains("ResourceKey")) {
                String registry = code.registryOf(value);
                if (registry != null) {
                    return registry;
                }
            }
            if (value instanceof Value.Call call) {
                List<Value> inner = new ArrayList<>(call.args());
                if (call.receiver() != null) {
                    inner.add(call.receiver());
                }
                String found = registryIn(code, inner, depth + 1);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    /**
     * {@code register(registry, "name", Name.class, info)}: a string followed by a class literal; since 26.4
     * {@code Registry.register(registry, "name", Name.TYPE)}: a string followed by the argument class's {@code TYPE}.
     */
    private static void registration(List<Value> args, Map<String, String> found) {
        for (int i = 0; i + 1 < args.size(); i++) {
            String name = Value.string(args.get(i));
            String argumentClass = switch (args.get(i + 1)) {
                case Value.Const(Value.ClassRef(String type)) -> type;
                case Value.Static(String owner, String field, String _) when field.equals("TYPE") -> owner;
                default -> null;
            };
            if (name != null && argumentClass != null) {
                found.putIfAbsent(name.indexOf(':') >= 0 ? name : "minecraft:" + name, argumentClass);
                return;
            }
        }
    }

    private static GameArgumentInfo describe(GameCode code, String parser, String argumentClass) {
        Set<String> values = new LinkedHashSet<>();
        String[] codec = new String[1];
        String registry = constructors(code, argumentClass, values, codec, 0);
        Boolean[] closed = {values.isEmpty() ? null : false};
        String owner = argumentClass;
        for (int depth = 0; owner != null && depth < 4; depth++) {
            for (Interpreter.Facts suggestions : code.factsNamed(owner, "listSuggestions")) {
                for (Value call : suggestions.calls()) {
                    if (call instanceof Value.Call c && SUGGESTION_PROVIDERS.contains(c.owner())
                            && c.name().startsWith("suggest") && !c.args().isEmpty()) {
                        values.addAll(code.strings(c.args().getFirst()));
                        closed[0] = closed[0] == null ? code.onlyEnumNames(c.args().getFirst())
                                : closed[0] && code.onlyEnumNames(c.args().getFirst());
                    }
                }
            }
            if (!values.isEmpty()) {
                break;
            }
            owner = code.classes().superclass(owner).filter(name -> name.startsWith("net/minecraft/")).orElse(null);
        }
        return new GameArgumentInfo(parser, registry, List.copyOf(values), codec[0],
                registry == null && Boolean.TRUE.equals(closed[0]));
    }

    /**
     * The registry {@code argumentClass}'s constructors pass on, adding the words of an enum they hand to
     * {@code StringRepresentableArgument} to {@code values}. An object a constructor creates is looked into too
     * ({@code new RawArgument(context)} whose constructor passes {@code Registries.SLOT_SOURCE}, 26.4). The first static
     * codec field passed on ({@code new ResourceOrIdArgument(context, Registries.ITEM_MODIFIER,
     * LootItemFunctions.DIRECT_CODEC)}: what inline values are read with) goes to {@code codec[0]}.
     */
    private static String constructors(GameCode code, String argumentClass, Set<String> values, String[] codec,
                                       int depth) {
        String registry = null;
        List<String> created = new ArrayList<>();
        for (Interpreter.Facts constructor : code.factsNamed(argumentClass, "<init>")) {
            for (Value call : constructor.calls()) {
                List<Value> args = switch (call) {
                    case Value.Call c -> c.args();
                    case Value.New n -> n.args();
                    default -> List.of();
                };
                if (call instanceof Value.New(String type, List<Value> _) && type.startsWith(argumentClass + "$")) {
                    created.add(type);
                }
                for (Value arg : args) {
                    if (registry == null) {
                        registry = code.registryOf(arg);
                    }
                    if (codec[0] == null && arg instanceof Value.Static(String owner, String field, String descriptor)
                            && CODEC_DESCRIPTOR.equals(descriptor)) {
                        codec[0] = owner + "." + field;
                    }
                    // StringRepresentableArgument(Codec, Supplier<E[]>): the values come from the supplier
                    if (call instanceof Value.Call c && c.name().equals("<init>") && arg instanceof Value.Lambda) {
                        values.addAll(code.strings(arg));
                    }
                }
            }
        }
        for (int i = 0; registry == null && depth == 0 && i < created.size(); i++) {
            registry = constructors(code, created.get(i), values, codec, depth + 1);
        }
        return registry;
    }
}
