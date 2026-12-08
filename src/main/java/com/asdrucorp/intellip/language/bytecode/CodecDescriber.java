package com.asdrucorp.intellip.language.bytecode;

import com.asdrucorp.intellip.language.DataPackLayout;
import com.asdrucorp.intellip.language.json.CodecType;
import com.asdrucorp.intellip.language.json.NumberRange;
import com.asdrucorp.intellip.language.json.Shape;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Turns an expression read from the game's code into what the codec it builds reads ({@link CodecType}). Codecs are
 * values built by calls, so this follows the calls: static fields to their initializer (memoized, cycle-guarded), the
 * game's own helper methods into their bodies (arguments substituted), record builders into their fields, and the
 * DataFixerUpper combinators by name ({@link CodecCombinators}), since their code is not in the jar. Registry references
 * are recognized by the registry key a codec is built from.
 *
 * <p>One describer reads many codecs, so a codec met twice is read once and gives the same {@link CodecType} (records
 * stay shared).
 */
final class CodecDescriber {

    static final String RECORD_BUILDER = "com/mojang/serialization/codecs/RecordCodecBuilder";
    static final String DFU = "com/mojang/serialization/";
    /** How deep one description goes; deep enough for client item models. */
    static final int MAX_DEPTH = 40;
    /** {@code CompoundTag.CODEC}: a compound with any keys. */
    private static final CodecType.Record ANY_COMPOUND = new CodecType.Record("net/minecraft/nbt/CompoundTag.CODEC");
    private static final String CODEC = "com/mojang/serialization/Codec";
    /** Owner of the marker a recursive codec's lambda is given for the codec itself; its name is an index. */
    private static final String SELF = "<recursive>";
    private static final String CACHEABLE_FUNCTION = "net/minecraft/commands/CacheableFunction";

    /** The values a method's parameters stand for; {@code parent} resolves parameters inside those values. */
    record Env(List<Value> values, Env parent) {
    }

    private final GameCode code;
    private final ClassIndex classes;
    private final CodecCombinators combinators;
    private final Map<String, CodecType> staticCodecs = new HashMap<>();
    private final Set<String> inProgress = new HashSet<>();
    /** The codecs {@code recursive(name, self -> …)} defines, by the index their {@link #SELF} marker names. */
    private final List<CodecType.Record> selves = new ArrayList<>();
    /** Times a description was cut short (a cycle or {@link #MAX_DEPTH}). */
    private int cuts;
    /** Every record codec met whose builder lambda captures nothing, by lambda. */
    private final Map<String, CodecType.Record> records = new LinkedHashMap<>();

    CodecDescriber(ClassIndex classes) {
        this.classes = classes;
        this.code = new GameCode(classes);
        this.combinators = new CodecCombinators(this, classes, code);
    }

    GameCode code() {
        return code;
    }

    /** Every shared record codec read so far. */
    List<CodecType.Record> records() {
        return List.copyOf(records.values());
    }

    /** What the codec that {@code value} (an expression read from the game's code) builds reads. */
    CodecType describe(Value value) {
        return describe(value, null, 0);
    }

    CodecType describe(Value value, Env env, int depth) {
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
            case Value.New(String type, List<Value> _) when type.startsWith(GameCodecs.COMPONENT_SERIALIZATION + "$") ->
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
        if (field.owner().equals(GameCodecs.COMPONENT_SERIALIZATION) && field.name().endsWith("CODEC")) {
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
        if (call.owner().equals(GameCodecs.COMPONENT_SERIALIZATION) && name.equals("createLegacyComponentMatcher")
                && args.size() == 3) {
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

        if (CodecRegistrations.isIdMapper(receiver) && returnsCodec(call)) {
            // ID_MAPPER.codec(Identifier.CODEC): the ids put into the mapper
            return new CodecType.Ref(CodecRegistrations.mapperKind(((Value.Static) receiver).owner()), false);
        }
        String registry = registryKey(receiver);
        for (int i = 0; registry == null && i < args.size(); i++) {
            registry = registryKey(resolve(args.get(i), env));
        }
        if (registry != null && returnsCodec(call)) {
            return registryCodec(call, registry, env, depth);
        }

        if (call.owner().startsWith(DFU)) {
            return combinators.describe(call, env, depth);
        }
        if (returnsCodec(call)) {
            CodecType names = combinators.enumCodec(call, env);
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

    /**
     * {@code MapCodec.recursive(name, self -> …)} (an effect's {@code hidden_effect} is another effect): the lambda is
     * given the codec it defines, which becomes the record it builds, pointing at itself.
     */
    CodecType recursive(Value.Lambda lambda, Env env, int depth) {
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

    /** What the codecs a lambda hands back read. */
    CodecType lambdaResult(Value.Lambda lambda, Env env, int depth) {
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
    CodecType.Record record(Value.Lambda lambda, Env env, int depth) {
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
    CodecType heldCodec(Value.Static holder, int depth) {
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
    String registryKey(Value value) {
        if (value instanceof Value.Static(String _, String _, String descriptor)
                && (descriptor.equals("L" + GameCode.RESOURCE_KEY + ";") || descriptor.endsWith("Registry;"))) {
            return code.registryOf(value);
        }
        return null;
    }

    /** {@code value} with parameters replaced by what {@code env} binds them to. */
    static Value resolve(Value value, Env env) {
        Value current = value;
        Env scope = env;
        for (int i = 0; i < 8 && current instanceof Value.Param(int index) && scope != null
                && index < scope.values().size(); i++) {
            current = scope.values().get(index);
            scope = scope.parent();
        }
        return current;
    }

    static String resolveString(Value value, Env env) {
        return Value.string(resolve(value, env));
    }

    private static boolean returnsCodec(Value.Call call) {
        String type = call.returnType();
        return type.endsWith("Codec") || type.endsWith("MapCodec") || type.endsWith("Decoder");
    }
}
