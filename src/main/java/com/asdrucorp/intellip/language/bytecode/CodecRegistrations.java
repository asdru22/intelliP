package com.asdrucorp.intellip.language.bytecode;

import com.asdrucorp.intellip.language.RegistryData;
import com.asdrucorp.intellip.language.json.CodecType;

import java.lang.classfile.MethodModel;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * What each type of a dispatching codec reads, from the game's registrations: {@code Registry.register(registry, "abs",
 * Absolute.MAP_CODEC)}, in a bootstrap method handed to {@code registerSimple(Registries.X, …)}, through a
 * {@code register(name, codec)} helper, in loops over enum constants or map entries, or put into an id mapper
 * ({@code ItemModels.ID_MAPPER.put(…)}, then {@code mapper:item_models}). Calls are {@link #note noted} while the classes
 * are walked, then {@link #variants resolved} once every bootstrap is known.
 */
final class CodecRegistrations {

    static final String REGISTRY = "net/minecraft/core/Registry";
    /** What a bootstrap method takes since 26.4 ({@code LootItemFunctions.bootstrap(WritableRegistry)}). */
    private static final String WRITABLE_REGISTRY = "net/minecraft/core/WritableRegistry";

    /** A {@code Registry.register(registry, name, value)} call inside {@code owner.method}. */
    private record Registration(String owner, MethodModel method, Value registry, Value name, Value value) {
    }

    private final ClassIndex classes;
    private final CodecDescriber describer;
    /** Bootstrap methods by "owner.name descriptor": registerSimple(Registries.X, Types::bootstrap). */
    private final Map<String, String> bootstraps = new HashMap<>();
    private final List<Registration> registrations = new ArrayList<>();

    CodecRegistrations(ClassIndex classes, CodecDescriber describer) {
        this.classes = classes;
        this.describer = describer;
    }

    /** The registry-like id of types kept in an id mapper: {@code ItemModels.ID_MAPPER} → {@code mapper:item_models}. */
    static String mapperKind(String owner) {
        String simple = owner.substring(owner.lastIndexOf('/') + 1);
        simple = simple.substring(simple.lastIndexOf('$') + 1);
        return "mapper:" + simple.replaceAll("([a-z0-9])([A-Z])", "$1_$2").toLowerCase(Locale.ROOT);
    }

    static boolean isIdMapper(Value value) {
        return value instanceof Value.Static(String _, String _, String descriptor) && descriptor.contains("IdMapper");
    }

    /**
     * Notes a {@code Registry.register(registry, name, value)} call, and a bootstrap method handed to a registry
     * ({@code registerSimple(Registries.LOOT_FUNCTION_TYPE, LootItemFunctions::bootstrap)}), whose {@code Registry}
     * parameter ({@code WritableRegistry} since 26.4, handed to {@code BuiltinRegistryBuilder.registerSimple}) is then
     * that registry.
     */
    void note(String owner, MethodModel method, Value.Call call) {
        if (call.owner().equals(REGISTRY) && call.name().startsWith("register") && call.args().size() == 3) {
            registrations.add(new Registration(owner, method, call.args().get(0), call.args().get(1), call.args().get(2)));
            return;
        }
        if (call.name().equals("put") && call.args().size() == 2 && isIdMapper(call.receiver())) {
            registrations.add(new Registration(owner, method, call.receiver(), call.args().get(0), call.args().get(1)));
            return;
        }
        String registry = null;
        Value.Lambda bootstrap = null;
        for (Value arg : call.args()) {
            if (registry == null) {
                registry = describer.registryKey(arg);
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

    /** Every noted registration as a variant, by type registry then type id. */
    Map<String, Map<String, CodecType>> variants() {
        Map<String, Map<String, CodecType>> variants = new LinkedHashMap<>();
        for (Registration registration : registrations) {
            try {
                resolve(registration, variants, 0);
            } catch (RuntimeException | StackOverflowError e) {
                // skip it
            }
        }
        Map<String, Map<String, CodecType>> frozen = new LinkedHashMap<>();
        variants.forEach((registry, types) -> frozen.put(registry, Map.copyOf(types)));
        return Map.copyOf(frozen);
    }

    /**
     * Turns a registration into a variant: the registry from a static field or the bootstrap parameter, the name from
     * a constant ({@code "abs"}, {@code Identifier.withDefaultNamespace("abs")}), the codec from the registered value
     * ({@code Absolute.MAP_CODEC}, {@code new LootItemFunctionType(SetItemCountFunction.MAP_CODEC)}). A helper whose
     * name or value is a parameter ({@code register(String name, MapCodec codec)}) is followed into the calls to it
     * from its own class.
     */
    private void resolve(Registration registration, Map<String, Map<String, CodecType>> variants, int depth) {
        String methodKey = registration.owner() + "." + registration.method().methodName().stringValue()
                + registration.method().methodType().stringValue();
        String registry = registration.registry() instanceof Value.Param ? bootstraps.get(methodKey)
                : isIdMapper(registration.registry()) ? mapperKind(((Value.Static) registration.registry()).owner())
                : describer.registryKey(registration.registry());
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
                                substitute(registration.value(), call.args())), variants, depth + 1);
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
                                    substitute(registration.value(), args)), variants, depth + 1);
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
                            ofConstant(registration.value(), created, 0)), variants, depth + 1);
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
        CodecType direct = describer.describe(value);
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
            CodecType type = describer.describe(arg);
            if (!(type instanceof CodecType.Unknown)) {
                return type;
            }
        }
        if (resolved instanceof Value.Call call && call.receiver() == null && classes.model(call.owner()).isPresent()) {
            // a type object made by a factory of the game's: SelectItemModelProperty.Type.create(MapCodec, Codec) returns
            // new Type(RecordCodecBuilder.mapCodec(…)) built from its arguments
            CodecDescriber.Env env = new CodecDescriber.Env(call.args(), null);
            List<CodecType> returned = new ArrayList<>();
            for (Value result : classes.facts(call.owner(), call.name(), call.descriptor()).returns()) {
                returned.add(describer.describe(result, env, 1));
            }
            CodecType type = CodecType.union(returned);
            if (!(type instanceof CodecType.Unknown)) {
                return type;
            }
        }
        return CodecType.UNKNOWN;
    }
}
