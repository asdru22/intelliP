package com.asdrucorp.intellip.language.bytecode;

import com.asdrucorp.intellip.language.DataPackLayout;
import com.asdrucorp.intellip.language.RegistryData;
import com.asdrucorp.intellip.language.json.CodecType;
import com.asdrucorp.intellip.language.json.NumberRange;
import com.asdrucorp.intellip.language.json.Shape;

import java.lang.classfile.MethodModel;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

/**
 * Reads the game's codecs out of its code: every {@code RecordCodecBuilder} with its fields and what each field reads
 * ({@code AdvancementRewards}: {@code experience} a number, {@code loot} loot tables, {@code recipes} recipes,
 * {@code function} a function), and the codec each data pack registry is loaded with where the code pairs them
 * ({@code new RegistryData(Registries.BIOME, Biome.DIRECT_CODEC)}).
 *
 * <p>Codecs are values built by calls, so this follows the calls: static fields to their initializer, the game's own
 * helper methods into their bodies (arguments substituted), and the DataFixerUpper combinators ({@code listOf},
 * {@code either}, {@code unboundedMap}, {@code dispatch}, {@code xmap} …) by name, since their code is not in the jar.
 * Registry references are recognized by the registry key a codec is built from ({@code ResourceKey.codec(Registries.RECIPE)},
 * {@code RegistryFileCodec.create(Registries.LOOT_TABLE, …)}, {@code BuiltInRegistries.ITEM.holderByNameCodec()}).
 * The one name this knows is {@code CacheableFunction}: function references have no registry.
 *
 * <p>Needs readable class names (Minecraft 26.1 and later); older jars give nothing.
 */
public final class GameCodecs {

    /**
     * @param records  every record codec of the game
     * @param roots    the codec of whole files of a data pack kind, by kind id, where the code pairs them
     * @param variants what each type of a dispatching codec reads, by type registry then type id:
     *                 {@code minecraft:context_float_provider_type} → {@code minecraft:abs} → its record, from
     *                 {@code Registry.register(registry, "abs", Absolute.MAP_CODEC)}; types kept in an id mapper instead
     *                 of a registry ({@code ItemModels.ID_MAPPER.put(…)}) are under {@code mapper:item_models}
     * @param folders  the codec files of a folder are read with, by folder name ({@code items} → {@code ClientItem.CODEC}),
     *                 where the code pairs a {@code FileToIdConverter.json("items")} with a codec
     */
    public record Result(List<CodecType.Record> records, Map<String, CodecType> roots,
                         Map<String, Map<String, CodecType>> variants, Map<String, CodecType> folders) {

        public static final Result EMPTY = new Result(List.of(), Map.of(), Map.of(), Map.of());
    }

    /** The registry-like id of types kept in an id mapper: {@code ItemModels.ID_MAPPER} → {@code mapper:item_models}. */
    static String mapperKind(String owner) {
        String simple = owner.substring(owner.lastIndexOf('/') + 1);
        simple = simple.substring(simple.lastIndexOf('$') + 1);
        return "mapper:" + simple.replaceAll("([a-z0-9])([A-Z])", "$1_$2").toLowerCase(Locale.ROOT);
    }

    private static boolean isIdMapper(Value value) {
        return value instanceof Value.Static(String _, String _, String descriptor) && descriptor.contains("IdMapper");
    }

    /** A {@code Registry.register(registry, name, value)} call inside {@code owner.method}. */
    private record Registration(String owner, MethodModel method, Value registry, Value name, Value value) {
    }

    private static final String RECORD_BUILDER = "com/mojang/serialization/codecs/RecordCodecBuilder";
    private static final String DFU = "com/mojang/serialization/";
    /** {@code CompoundTag.CODEC}: a compound with any keys. */
    private static final CodecType.Record ANY_COMPOUND = new CodecType.Record("net/minecraft/nbt/CompoundTag.CODEC");
    private static final String CODEC = "com/mojang/serialization/Codec";
    /** Owner of the marker a recursive codec's lambda is given for the codec itself; its name is an index. */
    private static final String SELF = "<recursive>";
    private static final String CACHEABLE_FUNCTION = "net/minecraft/commands/CacheableFunction";
    static final String COMPONENT_SERIALIZATION = "net/minecraft/network/chat/ComponentSerialization";
    private static final String REGISTRY = "net/minecraft/core/Registry";
    /** What a bootstrap method takes since 26.4 ({@code LootItemFunctions.bootstrap(WritableRegistry)}). */
    private static final String WRITABLE_REGISTRY = "net/minecraft/core/WritableRegistry";
    private static final String FILE_TO_ID = "net/minecraft/resources/FileToIdConverter";
    private static final int MAX_DEPTH = 40;

    private final GameCode code;
    private final ClassIndex classes;
    private final Map<String, CodecType> staticCodecs = new HashMap<>();
    private final Set<String> inProgress = new HashSet<>();
    /** The codecs {@code recursive(name, self -> …)} defines, by the index their {@link #SELF} marker names. */
    private final List<CodecType.Record> selves = new ArrayList<>();
    /** Times a description was cut short (a cycle or {@link #MAX_DEPTH}). */
    private int cuts;
    private final Map<String, CodecType.Record> records = new LinkedHashMap<>();

    private GameCodecs(ClassIndex classes) {
        this.classes = classes;
        this.code = new GameCode(classes);
    }

    public static Result read(ClassIndex classes) {
        if (classes.isEmpty()) {
            return Result.EMPTY;
        }
        GameCodecs reader = new GameCodecs(classes);
        Map<String, CodecType> roots = new LinkedHashMap<>();
        Map<String, CodecType> folders = new LinkedHashMap<>();
        /* Bootstrap methods by "owner.name descriptor": registerSimple(Registries.X, Types::bootstrap) */
        Map<String, String> bootstraps = new HashMap<>();
        List<Registration> registrations = new ArrayList<>();
        for (String className : List.copyOf(classes.names())) {
            boolean builds = classes.mentions(className, "RecordCodecBuilder");
            boolean pairs = classes.mentions(className, "ResourceKey") && classes.mentions(className, "Codec");
            boolean registers = classes.mentions(className, REGISTRY) || classes.mentions(className, "IdMapper");
            boolean lists = classes.mentions(className, FILE_TO_ID);
            if (lists) {
                try {
                    reader.folder(className, folders);
                } catch (RuntimeException | StackOverflowError e) {
                    // skip it
                }
            }
            if (!builds && !pairs && !registers) {
                continue;
            }
            for (MethodModel method : classes.methods(className)) {
                boolean init = method.methodName().equalsString("<clinit>");
                for (Value call : classes.facts(className, method).calls()) {
                    try {
                        if (builds && call instanceof Value.Call c && c.owner().equals(RECORD_BUILDER)
                                && !c.args().isEmpty() && c.args().getFirst() instanceof Value.Lambda lambda
                                && lambda.captured().isEmpty()) {
                            reader.record(lambda, null, 0);
                        }
                        if (pairs && init && call instanceof Value.New created) {
                            reader.root(created, roots);
                        }
                        if (registers && call instanceof Value.Call c) {
                            reader.registration(className, method, c, bootstraps, registrations);
                        }
                    } catch (RuntimeException | StackOverflowError e) {
                        // Odd code: skip it, never fail the whole read.
                    }
                }
            }
        }
        Map<String, Map<String, CodecType>> variants = new LinkedHashMap<>();
        for (Registration registration : registrations) {
            try {
                reader.resolve(registration, bootstraps, variants, 0);
            } catch (RuntimeException | StackOverflowError e) {
                // skip it
            }
        }
        Map<String, Map<String, CodecType>> frozen = new LinkedHashMap<>();
        variants.forEach((registry, types) -> frozen.put(registry, Map.copyOf(types)));
        return new Result(List.copyOf(reader.records.values()), Map.copyOf(roots), Map.copyOf(frozen),
                Map.copyOf(folders));
    }

    /**
     * A class that lists the files of a folder ({@code static final FileToIdConverter LISTER = FileToIdConverter.json("items")})
     * and reads them with a codec: one it parses with ({@code ClientItem.CODEC.parse(…)}) or hands over together with
     * the lister ({@code super(EquipmentClientInfo.CODEC, ASSET_LISTER)}).
     */
    private void folder(String className, Map<String, CodecType> found) {
        Map<String, String> listers = new HashMap<>();
        classes.staticInit(className).statics().forEach((field, value) -> {
            if (value instanceof Value.Call call && call.owner().equals(FILE_TO_ID) && call.name().equals("json")
                    && !call.args().isEmpty() && Value.string(call.args().getFirst()) != null) {
                listers.put(field.substring(field.lastIndexOf('.') + 1), Value.string(call.args().getFirst()));
            }
        });
        if (listers.isEmpty()) {
            return;
        }
        for (MethodModel method : classes.methods(className)) {
            for (Value value : classes.facts(className, method).calls()) {
                List<Value> args = switch (value) {
                    case Value.Call call when call.name().equals("parse") || call.name().equals("decode") -> {
                        List<Value> receiver = new ArrayList<>();
                        receiver.add(call.receiver());
                        yield receiver;
                    }
                    case Value.Call call -> call.args();
                    case Value.New created -> created.args();
                    default -> List.of();
                };
                String folder = null;
                Value codec = null;
                boolean parse = value instanceof Value.Call call && (call.name().equals("parse") || call.name().equals("decode"));
                for (Value arg : args) {
                    if (arg instanceof Value.Static(String owner, String name, String descriptor)) {
                        if (owner.equals(className) && listers.containsKey(name)) {
                            folder = listers.get(name);
                        } else if (codec == null && descriptor.endsWith("Codec;")) {
                            codec = arg;
                        }
                    }
                }
                if (parse && listers.size() == 1) {
                    folder = listers.values().iterator().next();
                }
                if (folder != null && codec != null && !found.containsKey(folder)) {
                    CodecType type = describe(codec, null, 0);
                    if (type instanceof CodecType.Record || type instanceof CodecType.Union
                            || type instanceof CodecType.Dispatch) {
                        found.put(folder, type);
                    }
                }
            }
        }
    }

    /**
     * Notes a {@code Registry.register(registry, name, value)} call, and a bootstrap method handed to a registry
     * ({@code registerSimple(Registries.LOOT_FUNCTION_TYPE, LootItemFunctions::bootstrap)}), whose {@code Registry}
     * parameter ({@code WritableRegistry} since 26.4, handed to {@code BuiltinRegistryBuilder.registerSimple}) is then
     * that registry.
     */
    private void registration(String owner, MethodModel method, Value.Call call, Map<String, String> bootstraps,
                              List<Registration> found) {
        if (call.owner().equals(REGISTRY) && call.name().startsWith("register") && call.args().size() == 3) {
            found.add(new Registration(owner, method, call.args().get(0), call.args().get(1), call.args().get(2)));
            return;
        }
        if (call.name().equals("put") && call.args().size() == 2 && isIdMapper(call.receiver())) {
            found.add(new Registration(owner, method, call.receiver(), call.args().get(0), call.args().get(1)));
            return;
        }
        String registry = null;
        Value.Lambda bootstrap = null;
        for (Value arg : call.args()) {
            if (registry == null) {
                registry = registryKey(arg);
            }
            if (arg instanceof Value.Lambda lambda && (lambda.descriptor().startsWith("(L" + REGISTRY + ";)")
                    || lambda.descriptor().startsWith("(L" + WRITABLE_REGISTRY + ";)"))) {
                bootstrap = lambda;
            }
        }
        if (registry != null && bootstrap != null) {
            bootstraps.putIfAbsent(bootstrap.owner() + "." + bootstrap.name() + bootstrap.descriptor(), registry);
        }
    }

    /**
     * Turns a registration into a variant: the registry from a static field or the bootstrap parameter, the name from
     * a constant ({@code "abs"}, {@code Identifier.withDefaultNamespace("abs")}), the codec from the registered value
     * ({@code Absolute.MAP_CODEC}, {@code new LootItemFunctionType(SetItemCountFunction.MAP_CODEC)}). A helper whose
     * name or value is a parameter ({@code register(String name, MapCodec codec)}) is followed into the calls to it
     * from its own class.
     */
    private void resolve(Registration registration, Map<String, String> bootstraps,
                         Map<String, Map<String, CodecType>> variants, int depth) {
        String methodKey = registration.owner() + "." + registration.method().methodName().stringValue()
                + registration.method().methodType().stringValue();
        String registry = registration.registry() instanceof Value.Param ? bootstraps.get(methodKey)
                : isIdMapper(registration.registry()) ? mapperKind(((Value.Static) registration.registry()).owner())
                : registryKey(registration.registry());
        boolean helper = registration.name() instanceof Value.Param || registration.value() instanceof Value.Param
                || (registration.registry() instanceof Value.Param && registry == null);
        if (helper) {
            // game rules: registerInteger(name, …) → registerInteger(6 args) → register(…) → Registry.register
            if (depth > 4) {
                return;
            }
            String name = registration.method().methodName().stringValue();
            String descriptor = registration.method().methodType().stringValue();
            for (MethodModel caller : classes.methods(registration.owner())) {
                for (Value value : classes.facts(registration.owner(), caller).calls()) {
                    if (value instanceof Value.Call call && call.owner().equals(registration.owner())
                            && call.name().equals(name) && call.descriptor().equals(descriptor)) {
                        resolve(new Registration(registration.owner(), caller,
                                substitute(registration.registry(), call.args()),
                                substitute(registration.name(), call.args()),
                                substitute(registration.value(), call.args())), bootstraps, variants, depth + 1);
                    }
                    if (value instanceof Value.Call call && call.name().equals("forEach") && call.args().size() == 1
                            && call.args().getFirst() instanceof Value.Lambda lambda
                            && lambda.owner().equals(registration.owner()) && lambda.name().equals(name)
                            && lambda.descriptor().equals(descriptor)) {
                        // MAP.forEach((key, codec) -> Registry.register(registry, name(key), codec)): once per entry
                        for (List<Value> entry : mapEntries(call.receiver())) {
                            List<Value> args = new ArrayList<>(lambda.captured());
                            args.addAll(entry);
                            resolve(new Registration(registration.owner(), caller,
                                    substitute(registration.registry(), args),
                                    substitute(registration.name(), args),
                                    substitute(registration.value(), args)), bootstraps, variants, depth + 1);
                        }
                    }
                }
            }
            return;
        }
        String constants = enumLooped(registration.name());
        if (constants != null && depth <= 4) {
            // for (SimpleDensityFunction f : SimpleDensityFunction.values()) register(registry, f.id(), f.codec())
            for (Value constant : classes.staticInit(constants).statics().values()) {
                if (constant instanceof Value.New created && created.owner().equals(constants)) {
                    resolve(new Registration(registration.owner(), registration.method(), registration.registry(),
                            ofConstant(registration.name(), created, 0),
                            ofConstant(registration.value(), created, 0)), bootstraps, variants, depth + 1);
                }
            }
            return;
        }
        String id = idOf(registration.name());
        if (registry == null || id == null) {
            return;
        }
        CodecType codec = registeredCodec(registration.value());
        if (!(codec instanceof CodecType.Record || codec instanceof CodecType.Union || codec instanceof CodecType.Dispatch
                || codec instanceof CodecType.Plain && registration.value() instanceof Value.New)) {
            // A type without fields (MapCodec.unit) or one this cannot read: still a valid type. A plain value an
            // object wraps (new GameRule(…, Codec.BOOL, …)) is kept: keyed maps of the registry shape each entry by it.
            codec = new CodecType.Record(registry + " " + id);
        }
        variants.computeIfAbsent(registry, r -> new LinkedHashMap<>()).putIfAbsent(RegistryData.normalize(id), codec);
    }

    /** {@code value} with the parameters of a static helper replaced by the arguments of a call to it. */
    private static Value substitute(Value value, List<Value> args) {
        if (value instanceof Value.Lambda(String owner, String name, String descriptor, List<Value> captured)) {
            // RuleTestType.register(name, codec): Registry.register(RULE_TEST, name, () -> codec)
            return new Value.Lambda(owner, name, descriptor, captured.stream().map(c -> substitute(c, args)).toList());
        }
        return switch (value) {
            case Value.Param(int index) when index < args.size() -> args.get(index);
            // a parameter inside an argument: new GameRule(…, Codec.intRange(min, max), …), ResourceKey.create(…, name)
            case Value.Call call -> new Value.Call(call.owner(), call.name(), call.descriptor(),
                    call.receiver() == null ? null : substitute(call.receiver(), args),
                    call.args().stream().map(arg -> substitute(arg, args)).toList());
            case Value.New(String owner, List<Value> created) ->
                    new Value.New(owner, new ArrayList<>(created.stream().map(arg -> substitute(arg, args)).toList()));
            default -> value;
        };
    }

    /** The enum whose constants a name reads in a loop ({@code values[i].id}, {@code values[i].id()}), or null. */
    private static String enumLooped(Value value) {
        return switch (value) {
            case Value.Element(Value.Call(String owner, String name, String _, Value _, List<Value> _))
                    when name.equals("values") -> owner;
            // Action.class.getEnumConstants()
            case Value.Element(Value.Call(String _, String name, String _, Value.Const(Value.ClassRef(String owner)),
                    List<Value> _)) when name.equals("getEnumConstants") -> owner;
            case Value.Field(Value receiver, String _, String _) -> enumLooped(receiver);
            case Value.Call call -> {
                String found = call.receiver() == null ? null : enumLooped(call.receiver());
                for (int i = 0; found == null && i < call.args().size(); i++) {
                    found = enumLooped(call.args().get(i));
                }
                yield found;
            }
            default -> null;
        };
    }

    /**
     * {@code value} with an enum constant put in for the loop element: its fields as its constructor sets them,
     * getters by the field they return.
     */
    private Value ofConstant(Value value, Value.New constant, int depth) {
        if (depth > 8) {
            return Value.UNKNOWN;
        }
        return switch (value) {
            case Value.Element _ -> constant;
            case Value.Field(Value receiver, String _, String name) when receiver instanceof Value.Element ->
                    fieldOf(constant, name);
            case Value.Call call when call.receiver() instanceof Value.Element && call.args().isEmpty() -> {
                List<Value> returns = classes.facts(constant.owner(), call.name(), call.descriptor()).returns();
                yield returns.size() == 1 && returns.getFirst() instanceof Value.Field(Value.Param(int index), String _,
                        String name) && index == 0 ? fieldOf(constant, name)
                        : returns.size() == 1 && returns.getFirst() instanceof Value.Const c ? c : Value.UNKNOWN;
            }
            case Value.Call call -> new Value.Call(call.owner(), call.name(), call.descriptor(),
                    call.receiver() == null ? null : ofConstant(call.receiver(), constant, depth + 1),
                    call.args().stream().map(arg -> ofConstant(arg, constant, depth + 1)).toList());
            case Value.New(String owner, List<Value> args) ->
                    new Value.New(owner, new ArrayList<>(args.stream().map(a -> ofConstant(a, constant, depth + 1)).toList()));
            default -> value;
        };
    }

    /**
     * The {@code put(key, value)} calls that fill a static map, built by a supplier
     * ({@code Util.make(() -> { Map map = new EnumMap(…); …; map.put(k, v); … })}).
     */
    private List<List<Value>> mapEntries(Value map) {
        if (!(map instanceof Value.Static(String owner, String name, String _))) {
            return List.of();
        }
        List<List<Value>> entries = new ArrayList<>();
        if (classes.staticValue(owner, name) instanceof Value.Call make) {
            for (Value arg : make.args()) {
                if (arg instanceof Value.Lambda supplier) {
                    for (Value put : classes.facts(supplier.owner(), supplier.name(), supplier.descriptor()).calls()) {
                        if (put instanceof Value.Call call && call.name().equals("put") && call.args().size() == 2) {
                            entries.add(call.args());
                        }
                    }
                }
            }
        }
        return entries;
    }

    /** The value an enum constant's constructor stores in a field, its parameters replaced by the constant's arguments. */
    private Value fieldOf(Value.New constant, String field) {
        for (MethodModel method : classes.methods(constant.owner())) {
            if (!method.methodName().equalsString("<init>")) {
                continue;
            }
            Value stored = classes.facts(constant.owner(), method).fields().get(field);
            if (stored != null && method.methodTypeSymbol().parameterCount() == constant.args().size()) {
                List<Value> args = new ArrayList<>();
                args.add(constant);
                args.addAll(constant.args());
                return substitute(stored, args);
            }
        }
        return Value.UNKNOWN;
    }

    /** The id a registration names: {@code "abs"}, {@code Identifier.withDefaultNamespace("abs")}, a key of it. */
    private static String idOf(Value value) {
        if (value instanceof Value.Const(String s)) {
            return s;
        }
        if (value instanceof Value.Call call) {
            for (Value arg : call.args()) {
                String id = idOf(arg);
                if (id != null) {
                    return id;
                }
            }
        }
        return null;
    }

    /** The codec of a registered value: the value itself, or the codec its wrapper is built from. */
    private CodecType registeredCodec(Value value) {
        CodecType direct = describe(value, null, 0);
        if (!(direct instanceof CodecType.Unknown)) {
            return direct;
        }
        Value resolved = value instanceof Value.Static(String owner, String name, String _)
                ? classes.staticValue(owner, name) : value;
        // new LootItemFunctionType(codec), or a type that is a lambda handing back the codec it captured (() -> codec)
        List<Value> parts = switch (resolved) {
            case Value.New(String _, List<Value> args) -> args;
            case Value.Lambda(String _, String _, String _, List<Value> captured) -> captured;
            case null, default -> List.of();
        };
        for (Value arg : parts) {
            CodecType type = describe(arg, null, 0);
            if (!(type instanceof CodecType.Unknown)) {
                return type;
            }
        }
        if (resolved instanceof Value.Call call && call.receiver() == null && classes.model(call.owner()).isPresent()) {
            // a type object made by a factory of the game's: SelectItemModelProperty.Type.create(MapCodec, Codec) returns
            // new Type(RecordCodecBuilder.mapCodec(…)) built from its arguments
            Env env = new Env(call.args(), null);
            List<CodecType> returned = new ArrayList<>();
            for (Value result : classes.facts(call.owner(), call.name(), call.descriptor()).returns()) {
                returned.add(describe(result, env, 1));
            }
            CodecType type = CodecType.union(returned);
            if (!(type instanceof CodecType.Unknown)) {
                return type;
            }
        }
        return CodecType.UNKNOWN;
    }

    /** What the codec in the static field {@code owner.name} reads. */
    public static CodecType describeField(ClassIndex classes, String owner, String name) {
        return new GameCodecs(classes).describe(new Value.Static(owner, name, "Lcom/mojang/serialization/Codec;"), null, 0);
    }

    /**
     * Describes many codecs with one reader, so a codec met twice is read once and gives the same {@link CodecType}
     * (records stay shared).
     */
    static Function<Value, CodecType> describer(ClassIndex classes) {
        GameCodecs reader = new GameCodecs(classes);
        return value -> reader.describe(value, null, 0);
    }

    /** What the codec that {@code value} (an expression read from the game's code) builds reads. */
    static CodecType describeValue(ClassIndex classes, Value value) {
        return new GameCodecs(classes).describe(value, null, 0);
    }

    /** {@code new RegistryData(Registries.X, X.DIRECT_CODEC)}: a registry key next to a codec. */
    private void root(Value.New created, Map<String, CodecType> roots) {
        String registry = null;
        CodecType codec = null;
        for (Value arg : created.args()) {
            if (registry == null && registryKey(arg) != null) {
                registry = registryKey(arg);
            } else if (codec == null && arg instanceof Value.Static(String _, String _, String descriptor)
                    && descriptor.contains("Codec;")) {
                CodecType type = describe(arg, null, 0);
                if (type instanceof CodecType.Record || type instanceof CodecType.Dispatch
                        || type instanceof CodecType.Union) {
                    codec = type;
                }
            }
        }
        if (registry != null && codec != null) {
            roots.putIfAbsent(registry, codec);
        }
    }

    /** The values a method's parameters stand for; {@code parent} resolves parameters inside those values. */
    private record Env(List<Value> values, Env parent) {
    }

    private CodecType describe(Value value, Env env, int depth) {
        if (value == null) {
            return CodecType.UNKNOWN;
        }
        if (depth > MAX_DEPTH) {
            cuts++;
            return CodecType.UNKNOWN;
        }
        return switch (value) {
            case Value.Param(int index) -> env != null && index < env.values().size()
                    ? describe(env.values().get(index), env.parent(), depth + 1) : CodecType.UNKNOWN;
            case Value.Static s -> describeStatic(s);
            case Value.Call call -> describeCall(call, env, depth);
            case Value.New(String type, List<Value> _) when type.startsWith(COMPONENT_SERIALIZATION + "$") ->
                    // ComponentSerialization.flatRestrictedCodec(max): an anonymous codec decoding with CODEC
                    CodecType.TEXT;
            case Value.New(String _, List<Value> args) -> {
                // a wrapper built from codecs (KeyDispatchDataCodec, a type object): what they read
                List<CodecType> parts = new ArrayList<>();
                for (Value arg : args) {
                    parts.add(describe(arg, env, depth + 1));
                }
                yield CodecType.union(parts);
            }
            default -> CodecType.UNKNOWN;
        };
    }

    private CodecType describeStatic(Value.Static field) {
        if (field.owner().equals(SELF)) {
            return selves.get(Integer.parseInt(field.name()));
        }
        if (field.owner().equals(CODEC)) {
            return switch (field.name()) {
                case "INT", "LONG", "SHORT", "BYTE" -> CodecType.Plain.number(NumberRange.INTEGER);
                case "FLOAT", "DOUBLE" -> CodecType.Plain.number(NumberRange.DECIMAL);
                case "BOOL" -> new CodecType.Plain(Shape.BOOLEAN, false);
                case "STRING" -> new CodecType.Plain(Shape.STRING, false);
                // a list of whole numbers: Vec3i and BlockPos ([x, y, z]), UUIDs, byte arrays
                case "INT_STREAM", "LONG_STREAM", "BYTE_BUFFER" ->
                        new CodecType.ListOf(CodecType.Plain.number(NumberRange.INTEGER));
                default -> CodecType.UNKNOWN;
            };
        }
        if (field.owner().equals("net/minecraft/nbt/CompoundTag") && field.name().equals("CODEC")) {
            // any compound (a spawner's entity, a falling block's block entity): open, nothing known about its keys
            return ANY_COMPOUND;
        }
        if (field.owner().equals(CACHEABLE_FUNCTION)) {
            return new CodecType.Ref(DataPackLayout.FUNCTION, false);
        }
        if (field.owner().equals(COMPONENT_SERIALIZATION) && field.name().endsWith("CODEC")) {
            return CodecType.TEXT;
        }
        if (field.name().equals("CODEC")
                && (field.owner().endsWith("/Identifier") || field.owner().endsWith("/ResourceLocation"))) {
            return new CodecType.Plain(Shape.STRING, true);
        }
        String key = field.owner() + "." + field.name();
        CodecType known = staticCodecs.get(key);
        if (known != null) {
            return known;
        }
        if (!inProgress.add(key)) {
            cuts++;
            return CodecType.UNKNOWN;
        }
        try {
            // A field's value is a fresh expression: memoized and cycle-guarded, so it starts at depth 0. What a cut
            // (cycle or depth) left incomplete is not memoized, or it would stay incomplete for every later use.
            int before = cuts;
            CodecType type = describe(classes.staticValue(field.owner(), field.name()), null, 0);
            if (cuts == before) {
                staticCodecs.put(key, type);
            }
            return type;
        } finally {
            inProgress.remove(key);
        }
    }

    private CodecType describeCall(Value.Call call, Env env, int depth) {
        String name = call.name();
        List<Value> args = call.args();
        Value receiver = call.receiver();

        if (call.owner().equals(RECORD_BUILDER) && !args.isEmpty() && args.getFirst() instanceof Value.Lambda lambda) {
            return record(lambda, env, depth + 1);
        }
        if (call.owner().equals(COMPONENT_SERIALIZATION) && name.equals("createLegacyComponentMatcher") && args.size() == 3) {
            CodecType matcher = matcher(args, env, depth);
            if (matcher != null) {
                return matcher;
            }
        }
        if (call.owner().equals("java/util/Optional") && name.equals("of") && args.size() == 1) {
            // new MemoryModuleType(Optional.of(codec))
            return describe(args.getFirst(), env, depth + 1);
        }
        switch (name) {
            case "fieldOf", "optionalFieldOf", "lenientOptionalFieldOf" -> {
                // a static helper of the game's with the same name (ItemStack.lenientOptionalFieldOf(key)) is followed below
                String field = args.isEmpty() || receiver == null ? null : resolveString(args.getFirst(), env);
                if (field == null && receiver == null) {
                    break;
                }
                if (field == null) {
                    return CodecType.UNKNOWN;
                }
                CodecType.Record single = new CodecType.Record("field");
                single.fields().put(field, describe(receiver, env, depth + 1));
                if (name.endsWith("ptionalFieldOf")) {
                    single.optional().add(field);
                }
                return single;
            }
            case "optionalField" -> {
                // Codec.optionalField(name, codec, lenient), behind ExtraCodecs.optionalAlwaysPresentFieldOf (item count)
                String field = receiver == null && args.size() >= 2 ? resolveString(args.getFirst(), env) : null;
                if (field != null) {
                    CodecType.Record single = new CodecType.Record("field");
                    single.fields().put(field, describe(args.get(1), env, depth + 1));
                    single.optional().add(field);
                    return single;
                }
            }
            case "listOf", "sizeLimitedListOf" -> {
                return new CodecType.ListOf(describe(receiver, env, depth + 1));
            }
            case "dispatchedMap" -> {
                // Codec.dispatchedMap(keyCodec, valueCodecOf): an object keyed by the key codec's registry
                Value keyCodec = receiver != null ? receiver : args.isEmpty() ? null : args.getFirst();
                CodecType keyType = keyCodec == null ? CodecType.UNKNOWN : describe(keyCodec, env, depth + 1);
                if (keyType instanceof CodecType.Ref keys) {
                    return new CodecType.KeyedMap(keys, keyedValues(receiver != null ? args : args.subList(1, args.size()),
                            env, depth));
                }
                if (keyType instanceof CodecType.Union(List<CodecType> members)) {
                    // either of two registries (component predicate types or component types): the first
                    for (CodecType member : members) {
                        if (member instanceof CodecType.Ref keys) {
                            return new CodecType.KeyedMap(new CodecType.Ref(keys.kind(), false));
                        }
                    }
                }
                // keys parsed from strings (DataComponentPatch's "!name"): the registry the parse function looks up
                String parsed = keyCodec == null ? null : parsedRegistry(resolve(keyCodec, env), 0);
                return parsed == null ? CodecType.UNKNOWN : new CodecType.KeyedMap(new CodecType.Ref(parsed, false));
            }
            case "dispatch", "dispatchMap", "partialDispatch", "dispatchStable" -> {
                String key = args.isEmpty() ? null : resolveString(args.getFirst(), env);
                return new CodecType.Dispatch(key == null ? "type" : key, describe(receiver, env, depth + 1));
            }
            default -> {
            }
        }

        if (isIdMapper(receiver) && returnsCodec(call)) {
            // ID_MAPPER.codec(Identifier.CODEC): the ids put into the mapper
            return new CodecType.Ref(mapperKind(((Value.Static) receiver).owner()), false);
        }
        String registry = registryKey(receiver);
        for (int i = 0; registry == null && i < args.size(); i++) {
            registry = registryKey(resolve(args.get(i), env));
        }
        if (registry != null && returnsCodec(call)) {
            return registryCodec(call, registry, env, depth);
        }

        if (call.owner().startsWith(DFU)) {
            return combinator(call, env, depth);
        }
        if (returnsCodec(call)) {
            CodecType names = enumCodec(call, env);
            if (names != null) {
                return names;
            }
        }
        if (classes.model(call.owner()).isPresent() && !returnsCodec(call)) {
            // Util.make(value, consumer): a game method handing back one of its arguments
            List<Value> values = new ArrayList<>();
            if (receiver != null) {
                values.add(receiver);
            }
            values.addAll(args);
            List<Value> returns = classes.facts(call.owner(), call.name(), call.descriptor()).returns();
            if (!returns.isEmpty() && returns.stream().allMatch(r -> r instanceof Value.Param(int index)
                    && index == ((Value.Param) returns.getFirst()).index() && index < values.size())) {
                return describe(values.get(((Value.Param) returns.getFirst()).index()), env, depth + 1);
            }
        }
        if (classes.model(call.owner()).isPresent() && returnsCodec(call)) {
            List<Value> values = new ArrayList<>();
            if (receiver != null) {
                values.add(receiver);
            }
            values.addAll(args);
            Env inner = new Env(values, env);
            List<CodecType> returned = new ArrayList<>();
            for (Value result : classes.facts(call.owner(), call.name(), call.descriptor()).returns()) {
                returned.add(describe(result, inner, depth + 1));
            }
            CodecType type = CodecType.union(returned);
            if (!(type instanceof CodecType.Unknown) || receiver == null) {
                return type;
            }
        }
        return receiver != null ? describe(receiver, env, depth + 1) : CodecType.UNKNOWN;
    }

    /**
     * {@code ComponentSerialization.createLegacyComponentMatcher(ID_MAPPER, Type::codec, "source")}: the codecs put into
     * the id mapper are its kinds. Null when the mapper is not a static field this can follow.
     */
    private CodecType matcher(List<Value> args, Env env, int depth) {
        String key = resolveString(args.get(2), env);
        if (key == null || !(resolve(args.getFirst(), env) instanceof Value.Static mapper)) {
            return null;
        }
        Map<String, CodecType> variants = new LinkedHashMap<>();
        for (Value value : classes.staticInit(mapper.owner()).calls()) {
            if (value instanceof Value.Call put && put.name().equals("put") && mapper.equals(put.receiver())
                    && put.args().size() == 2 && Value.string(put.args().getFirst()) != null) {
                variants.put(Value.string(put.args().getFirst()), describe(put.args().get(1), env, depth + 1));
            }
        }
        return variants.isEmpty() ? null : new CodecType.Variants(key, variants);
    }

    /** DataFixerUpper's own methods, whose code is not in the game jar, by what they are known to do. */
    private CodecType combinator(Value.Call call, Env env, int depth) {
        List<Value> args = call.args();
        if (call.name().equals("recursive") && !args.isEmpty() && args.getLast() instanceof Value.Lambda lambda) {
            return recursive(lambda, env, depth);
        }
        if (call.name().equals("lazyInitialized") && args.size() == 1
                && resolve(args.getFirst(), env) instanceof Value.Static holder) {
            CodecType held = heldCodec(holder, depth);
            if (held != null) {
                return held;
            }
        }
        List<CodecType> codecArgs = new ArrayList<>();
        for (Value arg : args) {
            if (arg instanceof Value.Lambda lambda) {
                codecArgs.add(lambdaResult(lambda, env, depth));
            } else {
                CodecType type = describe(arg, env, depth + 1);
                if (!(type instanceof CodecType.Unknown)) {
                    codecArgs.add(type);
                }
            }
        }
        switch (call.name()) {
            case "list" -> {
                return codecArgs.isEmpty() ? CodecType.UNKNOWN : new CodecType.ListOf(codecArgs.getFirst());
            }
            case "unboundedMap", "simpleMap" -> {
                if (codecArgs.size() < 2) {
                    return CodecType.UNKNOWN;
                }
                if (args.size() == 2 && codecArgs.size() == 2 && codecArgs.getFirst() instanceof CodecType.Plain keys && !keys.open()
                        && !keys.values().isEmpty()) {
                    // keyed by an enum's names (EntityEquipment: EquipmentSlot → item): a record of optional fields
                    CodecType.Record record = new CodecType.Record("map " + String.join("|", keys.values()));
                    keys.values().forEach(key -> record.fields().put(key, codecArgs.get(1)));
                    record.optional().addAll(keys.values());
                    return record;
                }
                return new CodecType.MapOf(codecArgs.get(1));
            }
            case "intRange", "floatRange", "doubleRange" -> {
                // Codec.intRange(min, max): both inclusive
                Double min = args.size() == 2 ? number(resolve(args.get(0), env)) : null;
                Double max = args.size() == 2 ? number(resolve(args.get(1), env)) : null;
                return CodecType.Plain.number(new NumberRange(call.name().equals("intRange"), min, false, max, false));
            }
            case "validate" -> {
                if (call.receiver() != null && args.size() == 1) {
                    return validated(describe(call.receiver(), env, depth + 1), resolve(args.getFirst(), env), env);
                }
            }
            case "string", "sizeLimitedString" -> {
                // Codec.string(min, max), Codec.sizeLimitedString(max): a string of limited length (book pages)
                if (call.receiver() == null) {
                    return new CodecType.Plain(Shape.STRING, false);
                }
            }
            case "stringResolver" -> {
                // Codec.stringResolver(toString, fromString): a name the game looks up (SkullBlock.Type)
                return new CodecType.Plain(Shape.STRING, false);
            }
            case "pair", "mapPair", "unit", "empty", "of" -> {
                return CodecType.UNKNOWN;
            }
            case "comapFlatMap", "flatXmap", "flatComapMap" -> {
                CodecType parsed = call.receiver() == null ? null : parsedNames(call, env, depth);
                if (parsed != null) {
                    return parsed;
                }
            }
            default -> {
            }
        }
        if (call.receiver() != null) {
            // xmap, validate, orElse, codec(), stable() …: what the receiver reads; withAlternative adds a form
            CodecType self = describe(call.receiver(), env, depth + 1);
            if (call.name().equals("withAlternative") || call.name().equals("either") || call.name().equals("xor")) {
                List<CodecType> all = new ArrayList<>(codecArgs);
                all.addFirst(self);
                return CodecType.union(all);
            }
            return self;
        }
        // either, withAlternative, xor, lazyInitialized, recursive …: any of the codecs it combines
        return CodecType.union(codecArgs);
    }

    /**
     * {@code Codec.STRING.comapFlatMap(TextColor::parseColor, …)}: a string whose parse function looks it up in a map of
     * its own class ({@code NAMED_COLORS.get(name)}) offers the names that class's static initializer registers
     * ({@code named("red", 0xFF5555)}). The parser may read other strings too ({@code #RRGGBB}), so the names are only
     * suggested. Null when the parse function reads no such map.
     */
    private CodecType parsedNames(Value.Call call, Env env, int depth) {
        if (call.args().isEmpty() || !(resolve(call.args().getFirst(), env) instanceof Value.Lambda parse)
                || !(describe(call.receiver(), env, depth + 1) instanceof CodecType.Plain plain)
                || plain.types() != Shape.STRING) {
            return null;
        }
        boolean readsMap = false;
        for (Value value : code.facts(parse.owner(), parse.name(), parse.descriptor()).calls()) {
            if (value instanceof Value.Call get && get.name().equals("get")
                    && get.receiver() instanceof Value.Static(String owner, String _, String descriptor)
                    && owner.equals(parse.owner()) && descriptor.equals("Ljava/util/Map;")) {
                readsMap = true;
            }
        }
        if (!readsMap) {
            return null;
        }
        List<String> names = List.copyOf(code.registered(parse.owner()));
        return names.isEmpty() ? null : CodecType.Plain.suggesting(names);
    }

    /**
     * {@code codec.validate(check)}: a number codec whose check compares the value with bounds gets those bounds
     * ({@code ExtraCodecs.POSITIVE_INT}); anything else reads what the codec reads.
     */
    private CodecType validated(CodecType codec, Value check, Env env) {
        if (codec instanceof CodecType.Plain plain && plain.range() != null && check instanceof Value.Lambda lambda) {
            List<Value> captured = new ArrayList<>();
            for (Value value : lambda.captured()) {
                captured.add(resolve(value, env));
            }
            NumberRange range = Bounds.read(classes, lambda, captured, plain.range().integer());
            if (range != null) {
                return new CodecType.Plain(plain.types(), plain.identifier(), range, plain.values(), plain.open());
            }
        }
        return codec;
    }

    /**
     * A codec of the constants of an enum ({@code StringRepresentable.fromEnum(Rarity::values)}): a string that is one of
     * their serialized names. A codec that also maps the names ({@code fromEnumWithMapping}) reads some string. Null when
     * the call is not given an enum's {@code values}.
     */
    private CodecType enumCodec(Value.Call call, Env env) {
        for (Value arg : call.args()) {
            if (resolve(arg, env) instanceof Value.Lambda lambda && lambda.name().equals("values")
                    && lambda.captured().isEmpty() && classes.isEnum(lambda.owner())) {
                List<String> names = code.enumNames(lambda.owner());
                if (names.isEmpty()) {
                    return null;
                }
                return call.args().size() == 1 ? CodecType.Plain.names(names) : new CodecType.Plain(Shape.STRING, false);
            }
        }
        if (call.name().equals("fromValues") && call.args().size() == 1
                && resolve(call.args().getFirst(), env) instanceof Value.Lambda supplier) {
            // StringRepresentable.fromValues(() -> SLOTS.toArray(…)): the names the values were built with
            List<String> names = List.copyOf(code.strings(supplier));
            if (!names.isEmpty()) {
                return CodecType.Plain.names(names);
            }
        }
        return null;
    }

    private static Double number(Value value) {
        return value instanceof Value.Const(Number n) ? n.doubleValue() : null;
    }

    /**
     * {@code MapCodec.recursive(name, self -> …)} (an effect's {@code hidden_effect} is another effect): the lambda is
     * given the codec it defines, which becomes the record it builds, pointing at itself.
     */
    private CodecType recursive(Value.Lambda lambda, Env env, int depth) {
        CodecType.Record self = new CodecType.Record("recursive " + lambda.owner() + "." + lambda.name());
        List<Value> values = new ArrayList<>(lambda.captured());
        values.add(new Value.Static(SELF, Integer.toString(selves.size()), ""));
        selves.add(self);
        List<CodecType> returned = new ArrayList<>();
        Env inner = new Env(values, env);
        for (Value result : code.facts(lambda.owner(), lambda.name(), lambda.descriptor()).returns()) {
            returned.add(describe(result, inner, depth + 1));
        }
        if (CodecType.union(returned) instanceof CodecType.Record record) {
            self.fields().putAll(record.fields());
            self.optional().addAll(record.optional());
            return self;
        }
        return CodecType.union(returned);
    }

    /**
     * The codec a {@code dispatchedMap}'s value function hands back when it is the same for every key
     * ({@code holder -> Codec.STRING.comapFlatMap(…)}); null when it depends on the key ({@code type -> type.codec()}).
     */
    private CodecType keyedValues(List<Value> args, Env env, int depth) {
        if (args.isEmpty() || !(args.getFirst() instanceof Value.Lambda lambda)) {
            return null;
        }
        CodecType values = lambdaResult(lambda, env, depth);
        return values instanceof CodecType.Unknown ? null : values;
    }

    private CodecType lambdaResult(Value.Lambda lambda, Env env, int depth) {
        if (lambda.owner().startsWith(DFU) && !lambda.captured().isEmpty()) {
            // a bound method reference into DataFixerUpper, whose code is not in the game jar
            // (Codec.lazyInitialized(MAP_CODEC::codec), ItemStack.CODEC): that call on the captured receiver
            List<Value> captured = lambda.captured();
            return describe(new Value.Call(lambda.owner(), lambda.name(), lambda.descriptor(), captured.getFirst(),
                    captured.subList(1, captured.size())), env, depth + 1);
        }
        List<CodecType> returned = new ArrayList<>();
        Env inner = new Env(lambda.captured(), env);
        for (Value result : code.facts(lambda.owner(), lambda.name(), lambda.descriptor()).returns()) {
            returned.add(describe(result, inner, depth + 1));
        }
        return CodecType.union(returned);
    }

    /** A codec built from a registry key: ids of it, a list or tag of them, or the entry written inline. */
    private CodecType registryCodec(Value.Call call, String registry, Env env, int depth) {
        String owner = call.owner();
        String method = call.name().toLowerCase(Locale.ROOT);
        // RegistryCodecs.holderSet / homogeneousList, HolderSetCodec: "#tag", "id" or ["id", …]; RegistryCodecs.holder: one
        boolean holderSet = owner.contains("HolderSet") || method.contains("set") || method.contains("list");
        boolean inlineAllowed = owner.contains("RegistryFileCodec") || owner.contains("RegistryCodecs") || holderSet;
        boolean tags = owner.endsWith("/TagKey") || method.contains("tag");
        // TagKey.codec reads a tag id without '#' ("minecraft:doors"); hashedCodec and holder sets take "#minecraft:doors"
        boolean tagIds = owner.endsWith("/TagKey") && call.name().equals("codec");
        CodecType.Ref ref = tagIds ? new CodecType.Ref(registry, false, true) : new CodecType.Ref(registry, tags || holderSet);
        List<CodecType> forms = new ArrayList<>();
        forms.add(ref);
        if (holderSet) {
            forms.add(new CodecType.ListOf(new CodecType.Ref(registry, false)));
        }
        if (inlineAllowed) {
            for (Value arg : call.args()) {
                CodecType inline = describe(arg, env, depth + 1);
                if (!(inline instanceof CodecType.Unknown) && !(inline instanceof CodecType.Ref)) {
                    forms.add(holderSet ? new CodecType.ListOf(inline) : inline);
                }
            }
        }
        return CodecType.union(forms);
    }

    /**
     * The record a {@code RecordCodecBuilder.create(i -> i.group(…))} lambda builds: every
     * {@code codec.fieldOf("name").forGetter(…)} in it, including those of helper methods it calls with the builder
     * instance ({@code LootPoolSingletonContainer.singletonFields(i)}) and of map codecs it inlines.
     */
    private CodecType.Record record(Value.Lambda lambda, Env env, int depth) {
        String key = lambda.owner() + "." + lambda.name() + lambda.descriptor();
        boolean shared = lambda.captured().isEmpty();
        if (shared && records.containsKey(key)) {
            return records.get(key);
        }
        CodecType.Record record = new CodecType.Record(key);
        if (shared) {
            records.put(key, record);
        }
        collectFields(code.facts(lambda.owner(), lambda.name(), lambda.descriptor()),
                new Env(lambda.captured(), env), record, depth, 0);
        return record;
    }

    private void collectFields(Interpreter.Facts facts, Env env, CodecType.Record record, int depth, int helpers) {
        for (Value value : facts.calls()) {
            if (!(value instanceof Value.Call call)) {
                continue;
            }
            if (call.name().equals("forGetter") && call.receiver() != null) {
                CodecType part = describe(call.receiver(), env, depth + 1);
                if (part instanceof CodecType.Record fields && fields != record) {
                    fields.fields().forEach((name, type) -> record.fields().merge(name, type,
                            (a, b) -> CodecType.union(List.of(a, b))));
                    record.optional().addAll(fields.optional());
                } else if (part instanceof CodecType.Variants(String key, Map<String, CodecType> variants)) {
                    // a legacy matcher: the key that may name the kind, and the fields of every kind, each optional
                    record.fields().putIfAbsent(key, new CodecType.Plain(Shape.STRING, false));
                    record.optional().add(key);
                    variants.values().forEach(variant -> {
                        if (variant instanceof CodecType.Record fields) {
                            fields.fields().forEach((name, type) -> {
                                record.fields().putIfAbsent(name, type);
                                record.optional().add(name);
                            });
                        }
                    });
                } else if (part instanceof CodecType.Union(List<CodecType> members)) {
                    // Codec.mapEither(a, b): the fields of either form, each optional
                    for (CodecType member : members) {
                        if (member instanceof CodecType.Record fields && fields != record) {
                            fields.fields().forEach((name, type) -> {
                                record.fields().putIfAbsent(name, type);
                                record.optional().add(name);
                            });
                        }
                    }
                } else if (part instanceof CodecType.Dispatch(String key, CodecType type)) {
                    // an inlined dispatch map codec ("property": …): its key is a field naming the type, whose codec
                    // adds the rest of the fields
                    record.fields().putIfAbsent(key, type);
                    record.inlined().putIfAbsent(key, type);
                }
            } else if (helpers < 3 && call.receiver() == null && call.descriptor().contains("RecordCodecBuilder$Instance")
                    && classes.model(call.owner()).isPresent()) {
                List<Value> values = new ArrayList<>(call.args());
                collectFields(classes.facts(call.owner(), call.name(), call.descriptor()), new Env(values, env),
                        record, depth + 1, helpers + 1);
            }
        }
    }

    /**
     * The codec a {@code MutableObject} static field is given in its class's static initializer
     * ({@code CODEC = Util.make(…, CODEC_REFERENCE::setValue)}, or {@code CODEC_REFERENCE.setValue(…)}), for
     * {@code Codec.lazyInitialized(CODEC_REFERENCE)}; null when nothing sets it.
     */
    private CodecType heldCodec(Value.Static holder, int depth) {
        if (!(classes.staticValue(holder.owner(), holder.name()) instanceof Value.New(String type, List<Value> _))
                || !type.endsWith("/MutableObject")) {
            return null;
        }
        Interpreter.Facts init = classes.staticInit(holder.owner());
        for (Value value : init.calls()) {
            if (!(value instanceof Value.Call call)) {
                continue;
            }
            if (call.name().equals("setValue") && holder.equals(call.receiver()) && call.args().size() == 1) {
                return describe(call.args().getFirst(), null, depth + 1);
            }
            boolean sets = call.args().stream().anyMatch(arg -> arg instanceof Value.Lambda(String _, String name,
                    String _, List<Value> captured) && name.equals("setValue") && captured.contains(holder));
            if (sets) {
                // CODEC = Util.make(codec, holder::setValue): the field make's result is stored in, read (cycle-guarded)
                for (Map.Entry<String, Value> stored : init.statics().entrySet()) {
                    if (stored.getValue() == call) {
                        String key = stored.getKey();
                        int dot = key.lastIndexOf('.');
                        return describeStatic(new Value.Static(key.substring(0, dot), key.substring(dot + 1),
                                "Lcom/mojang/serialization/Codec;"));
                    }
                }
            }
        }
        return null;
    }

    /**
     * The registry a string codec's parse function looks its value up in ({@code Codec.STRING.flatXmap(s ->
     * BuiltInRegistries.DATA_COMPONENT_TYPE.getValue(…))}), or null.
     */
    private String parsedRegistry(Value codec, int depth) {
        Value value = codec instanceof Value.Static(String owner, String name, String _) && depth == 0
                ? classes.staticValue(owner, name) : codec;
        if (!(value instanceof Value.Call call) || call.args().isEmpty()
                || !(call.name().equals("flatXmap") || call.name().equals("comapFlatMap"))
                || !(call.args().getFirst() instanceof Value.Lambda parse)) {
            return null;
        }
        for (Value inner : code.facts(parse.owner(), parse.name(), parse.descriptor()).calls()) {
            if (inner instanceof Value.Call get && get.name().equals("getValue") && registryKey(get.receiver()) != null) {
                return registryKey(get.receiver());
            }
        }
        return null;
    }

    /** The registry a value is the key of ({@code Registries.ITEM}) or a registry of ({@code BuiltInRegistries.ITEM}). */
    private String registryKey(Value value) {
        if (value instanceof Value.Static(String _, String _, String descriptor)
                && (descriptor.equals("L" + GameCode.RESOURCE_KEY + ";") || descriptor.endsWith("Registry;"))) {
            return code.registryOf(value);
        }
        return null;
    }

    private static Value resolve(Value value, Env env) {
        Value current = value;
        Env scope = env;
        for (int i = 0; i < 8 && current instanceof Value.Param(int index) && scope != null
                && index < scope.values().size(); i++) {
            current = scope.values().get(index);
            scope = scope.parent();
        }
        return current;
    }

    private static String resolveString(Value value, Env env) {
        return Value.string(resolve(value, env));
    }

    private static boolean returnsCodec(Value.Call call) {
        String type = call.returnType();
        return type.endsWith("Codec") || type.endsWith("MapCodec") || type.endsWith("Decoder");
    }
}
