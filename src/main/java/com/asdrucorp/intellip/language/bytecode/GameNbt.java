package com.asdrucorp.intellip.language.bytecode;

import com.asdrucorp.intellip.language.RegistryData;
import com.asdrucorp.intellip.language.json.CodecType;
import com.asdrucorp.intellip.language.json.Shape;
import com.asdrucorp.intellip.language.nbt.NbtSchemas;
import com.asdrucorp.intellip.language.nbt.NbtType;

import java.lang.classfile.Attributes;
import java.lang.classfile.MethodModel;
import java.lang.reflect.AccessFlag;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

/**
 * Reads, from the game's code, which NBT keys each entity and block entity reads. There is no report and no codec for a
 * whole entity: an entity reads its NBT in {@code load(ValueInput)} and {@code readAdditionalSaveData(ValueInput)}
 * ({@code input.getBooleanOr("NoAI", false)}, {@code input.read("Brain", Brain.Packed.CODEC)}), a block entity in
 * {@code loadAdditional(ValueInput)}. This finds each entity's class from its {@code EntityType} registration
 * ({@code register(EntityTypeIds.ZOMBIE, EntityType.Builder.of(Zombie::new, …))}), each block entity's from its
 * {@code BlockEntityType} registration, then walks those methods: calls on {@code this} dispatch on the entity's own
 * class (so a subclass' override is read), {@code super} calls go up, and any method or lambda the input is handed to
 * is followed, with its parameters bound to what the caller passed (a helper that takes the key as a parameter reads
 * that key). {@code input.child("x")} and {@code childrenList("x")} open nested compounds. The value of each key is
 * typed by the getter ({@code getIntOr} is an int) or by the codec passed to {@code read} ({@link GameCodecs}).
 *
 * <p>Best effort: a key computed at run time, or an input handed to code that cannot be read (an interface method, a
 * class outside the jar), marks that compound incomplete, and unknown keys are then not worth a warning. An input handed
 * to another entity's {@code load} ({@code Passengers}) marks that compound as a whole entity, keyed by its {@code id}.
 */
public final class GameNbt {

    static final String VALUE_INPUT = "net/minecraft/world/level/storage/ValueInput";
    static final String VALUE_OUTPUT = "net/minecraft/world/level/storage/ValueOutput";
    private static final String DATA_COMPONENT_TYPE = "minecraft:data_component_type";
    private static final String NBT_PREDICATE = "net/minecraft/advancements/predicates/NbtPredicate";
    static final String ENTITY = "net/minecraft/world/entity/Entity";
    static final String BLOCK_ENTITY = "net/minecraft/world/level/block/entity/BlockEntity";
    private static final String ENTITY_BUILDER = "net/minecraft/world/entity/EntityType$Builder";
    private static final String ENTITY_TYPE = "net/minecraft/world/entity/EntityType";
    private static final String BLOCK_ENTITY_SUPPLIER = "BlockEntityType$BlockEntitySupplier";
    private static final String BLOCK = "Lnet/minecraft/world/level/block/Block;";
    private static final String COLOR_COLLECTION = "net/minecraft/world/level/block/ColorCollection";
    private static final String DYE_COLOR = "net/minecraft/world/item/DyeColor";
    private static final String REGISTRIES = "net/minecraft/core/registries/Registries";
    private static final String LOAD_DESCRIPTOR = "(L" + VALUE_INPUT + ";)V";
    private static final int MAX_DEPTH = 40;

    private final ClassIndex classes;
    private final Function<Value, CodecType> codecs;
    private final Map<CodecType, NbtType> converted = new IdentityHashMap<>();
    /** Whether the walk in progress reads what the game saves (an output) rather than what it loads. */
    private boolean writing;
    /** The compound an output created during a save walk writes to ({@code TagValueOutput.createWithContext}). */
    private NbtType.Compound outputRoot;

    /** The codec of every item component ({@code custom_name} …), for compounds keyed by component type. */
    private Map<String, CodecType> components;

    private GameNbt(ClassIndex classes) {
        this.classes = classes;
        this.codecs = GameCodecs.describer(classes);
    }

    private Map<String, Map<String, CodecType>> variants;

    /**
     * The codec of each type the game registers, by registry ({@code minecraft:data_component_predicate_type}): read
     * from the whole jar, so only once an object keyed by such a registry turns up.
     */
    private Map<String, Map<String, CodecType>> variants() {
        if (variants == null) {
            variants = GameCodecs.read(classes).variants();
        }
        return variants;
    }

    private Map<String, CodecType> components() {
        if (components == null) {
            components = GameComponents.itemComponents(classes);
        }
        return components;
    }

    /** What every entity and block entity of the jar reads; {@link NbtSchemas#EMPTY} when the jar cannot be read. */
    public static NbtSchemas read(ClassIndex classes) {
        if (classes.isEmpty() || classes.model(ENTITY).isEmpty()) {
            return NbtSchemas.EMPTY;
        }
        try {
            return new GameNbt(classes).readAll();
        } catch (RuntimeException | StackOverflowError e) {
            return NbtSchemas.EMPTY;
        }
    }

    /** The classes the registrations name: entity id and block entity id to class, block id to block entity id. */
    private record Registrations(Map<String, String> entityClasses, Map<String, String> blockEntityClasses,
                                 Map<String, String> blocks) {
    }

    private NbtSchemas readAll() {
        Registrations registrations = findRegistrations();
        NbtType.Compound common = readCommonEntityKeys();
        Map<String, NbtType.Compound> entities = new LinkedHashMap<>();
        registrations.entityClasses().forEach((id, entityClass) -> {
            NbtType.Compound root = read(entityClass, "load");
            root.addAll(common);
            written(root, entityClass, NBT_PREDICATE, "getEntityTagToCompare",
                    "(L" + ENTITY + ";)Lnet/minecraft/nbt/CompoundTag;");
            entities.put(id, root);
        });
        Map<String, NbtType.Compound> blockEntities = new LinkedHashMap<>();
        registrations.blockEntityClasses().forEach((id, blockEntityClass) -> {
            NbtType.Compound root = read(blockEntityClass, "loadWithComponents");
            written(root, blockEntityClass, blockEntityClass, "saveWithFullMetadata",
                    "(Lnet/minecraft/core/HolderLookup$Provider;)Lnet/minecraft/nbt/CompoundTag;");
            blockEntities.put(id, root);
        });
        return new NbtSchemas(entities, blockEntities, registrations.blocks());
    }

    /** Reads the static initializers that register entity types and block entity types. */
    private Registrations findRegistrations() {
        Map<String, String> entityClasses = new LinkedHashMap<>();
        Map<String, String> blockEntityClasses = new LinkedHashMap<>();
        Map<String, String> blocks = new LinkedHashMap<>();
        for (String className : List.copyOf(classes.names())) {
            boolean entities = classes.mentions(className, ENTITY_BUILDER);
            boolean blockEntities = classes.mentions(className, BLOCK_ENTITY_SUPPLIER);
            if (!entities && !blockEntities) {
                continue;
            }
            Interpreter.Facts init = classes.staticInit(className);
            Map<Value, String> fields = new IdentityHashMap<>();
            init.statics().forEach((field, value) -> fields.put(value, field.substring(field.lastIndexOf('.') + 1)));
            for (Value value : init.calls()) {
                if (value instanceof Value.Call call && call.receiver() == null) {
                    if (entities) {
                        entityRegistration(call, entityClasses, className, fields.get(call));
                    }
                    if (blockEntities) {
                        blockEntityRegistration(call, blockEntityClasses, blocks);
                    }
                }
            }
        }
        return new Registrations(entityClasses, blockEntityClasses, blocks);
    }

    /** What every entity reads, whatever its type: the static helpers of {@code EntityType} that take a value input. */
    private NbtType.Compound readCommonEntityKeys() {
        NbtType.Compound common = new NbtType.Compound(true, true);
        for (MethodModel method : classes.methods(ENTITY_TYPE)) {
            if (method.flags().has(AccessFlag.STATIC) && method.methodType().stringValue().contains(VALUE_INPUT)) {
                List<Bound> params = new ArrayList<>();
                for (var parameter : method.methodTypeSymbol().parameterList()) {
                    params.add(parameter.descriptorString().contains(VALUE_INPUT) ? new Scope(common) : null);
                }
                new Walk(ENTITY_TYPE).method(ENTITY_TYPE, method, params, 0);
            }
        }
        common.dispatch(null);
        return common;
    }

    /**
     * Adds to {@code root} what {@code data get} sees of {@code self}: what {@code owner.method} saves (the entity or
     * block entity is its first argument or {@code this}). Keys only saved are marked
     * {@linkplain NbtType.Compound#isWriteOnly write-only}.
     */
    private void written(NbtType.Compound root, String self, String owner, String method, String descriptor) {
        Found found = lookup(owner, method, descriptor);
        if (found == null) {
            root.writeIncomplete();
            return;
        }
        writing = true;
        outputRoot = root;
        try {
            List<Bound> params = new ArrayList<>();
            params.add(This.INSTANCE);
            if (!found.method().flags().has(AccessFlag.STATIC)) {
                params.add(null);
            }
            new Walk(self).method(found.owner(), found.method(), params, 0);
        } finally {
            writing = false;
            outputRoot = null;
        }
    }

    /** The compound {@code self.<method>(ValueInput)} reads. */
    private NbtType.Compound read(String self, String method) {
        NbtType.Compound root = new NbtType.Compound(true, true);
        Found found = lookup(self, method, LOAD_DESCRIPTOR);
        if (found == null) {
            root.incomplete();
            return root;
        }
        new Walk(self).method(found.owner(), found.method(), List.of(This.INSTANCE, new Scope(root)), 0);
        return root;
    }

    // --- registrations ---------------------------------------------------------------------------------------------

    /** {@code register(EntityTypeIds.ZOMBIE, EntityType.Builder.of(Zombie::new, MobCategory.MONSTER)…)}. */
    private void entityRegistration(Value.Call call, Map<String, String> found, String owner, String field) {
        if (!call.descriptor().contains(ENTITY_BUILDER) || call.args().size() < 2) {
            return;
        }
        Value.Call of = null;
        for (Value arg : call.args()) {
            of = builderOf(arg, 0);
            if (of != null) {
                break;
            }
        }
        String id = idOf(call.args().getFirst(), 0);
        if (of == null || id == null) {
            return;
        }
        // Builder.of(Zombie::new, …), or Builder.createNothing(…) for types the game never creates from data
        String entityClass = of.name().equals("of") && !of.args().isEmpty()
                ? createdClass(of.args().getFirst(), ENTITY, 0) : null;
        if (entityClass == null && field != null) {
            entityClass = declaredClass(owner, field);
        }
        if (entityClass != null) {
            found.putIfAbsent(RegistryData.normalize(id), entityClass);
        }
    }

    /**
     * The entity class a type field declares ({@code EntityType<Player> PLAYER}), for types built without a factory. An
     * abstract class stands for its one concrete subclass outside the client ({@code ServerPlayer}) when there is one.
     */
    private String declaredClass(String owner, String field) {
        String signature = classes.model(owner).flatMap(model -> model.fields().stream()
                        .filter(f -> f.fieldName().equalsString(field)).findFirst())
                .flatMap(f -> f.findAttribute(Attributes.signature()))
                .map(attribute -> attribute.signature().stringValue()).orElse(null);
        if (signature == null || !signature.contains("<L")) {
            return null;
        }
        String declared = signature.substring(signature.indexOf("<L") + 2, signature.indexOf(';', signature.indexOf("<L")));
        if (!classes.extendsClass(declared, ENTITY)) {
            return null;
        }
        boolean isAbstract = classes.model(declared).map(model -> model.flags().has(AccessFlag.ABSTRACT)).orElse(false);
        if (!isAbstract) {
            return declared;
        }
        List<String> concrete = classes.names().stream()
                .filter(name -> !name.startsWith("net/minecraft/client/") && !name.equals(declared)
                        && classes.extendsClass(name, declared)
                        && classes.model(name).map(model -> !model.flags().has(AccessFlag.ABSTRACT)).orElse(false))
                .toList();
        return concrete.size() == 1 ? concrete.getFirst() : declared;
    }

    /** The {@code EntityType.Builder.of(factory, category)} or {@code createNothing} call starting a builder chain. */
    private static Value.Call builderOf(Value value, int depth) {
        if (depth > 32 || !(value instanceof Value.Call call)) {
            return null;
        }
        if (call.owner().equals(ENTITY_BUILDER) && call.receiver() == null
                && (call.name().equals("of") || call.name().equals("createNothing"))) {
            return call;
        }
        return builderOf(call.receiver(), depth + 1);
    }

    /** {@code register(BlockEntityTypeIds.FURNACE, FurnaceBlockEntity::new, Blocks.FURNACE)}. */
    private void blockEntityRegistration(Value.Call call, Map<String, String> found, Map<String, String> blocks) {
        if (!call.descriptor().contains(BLOCK_ENTITY_SUPPLIER) || call.args().size() < 2) {
            return;
        }
        String id = idOf(call.args().getFirst(), 0);
        Value supplier = call.args().stream().filter(arg -> arg instanceof Value.Lambda).findFirst().orElse(null);
        String blockEntityClass = supplier == null ? null : createdClass(supplier, BLOCK_ENTITY, 0);
        if (id == null || blockEntityClass == null) {
            return;
        }
        String type = RegistryData.normalize(id);
        found.putIfAbsent(type, blockEntityClass);
        Set<String> blockIds = new LinkedHashSet<>();
        for (Value arg : call.args().subList(1, call.args().size())) {
            blockIds(arg, blockIds, 0);
        }
        blockIds.forEach(block -> blocks.putIfAbsent(RegistryData.normalize(block), type));
    }

    /** The ids of the {@code Blocks.X} constants an expression names ({@code new Block[]{Blocks.FURNACE}}). */
    private void blockIds(Value value, Set<String> found, int depth) {
        if (depth > 6) {
            return;
        }
        switch (value) {
            case Value.Static(String owner, String name, String descriptor) when descriptor.equals(BLOCK) -> {
                String id = idOf(classes.staticValue(owner, name), 0);
                if (id != null) {
                    found.add(id);
                }
            }
            case Value.Static(String owner, String name, String descriptor)
                    when descriptor.equals("L" + COLOR_COLLECTION + ";") -> found.addAll(colored(classes.staticValue(owner, name), 0));
            case Value.Array(List<Value> elements) -> elements.forEach(e -> blockIds(e, found, depth + 1));
            case Value.Call call -> {
                if (call.receiver() != null) {
                    blockIds(call.receiver(), found, depth + 1);
                }
                call.args().forEach(arg -> blockIds(arg, found, depth + 1));
            }
            default -> {
            }
        }
    }

    /**
     * The ids of a block per dye color ({@code Blocks.BANNER = ColorCollection.registerBlocks(BlockItemIds.BANNER, …)},
     * {@code BANNER = createSimpleColored("banner")}, which calls {@code prefixWithColor}): {@code white_banner} ….
     */
    private List<String> colored(Value value, int depth) {
        if (depth > 4 || !(value instanceof Value.Call call)) {
            return List.of();
        }
        if (call.owner().equals(COLOR_COLLECTION) && call.name().startsWith("register") && !call.args().isEmpty()
                && call.args().getFirst() instanceof Value.Static(String owner, String name, String _)) {
            return colored(classes.staticValue(owner, name), depth + 1);
        }
        boolean prefixed = classes.facts(call.owner(), call.name(), call.descriptor()).calls().stream()
                .anyMatch(c -> c instanceof Value.Call inner && inner.owner().equals(COLOR_COLLECTION)
                        && inner.name().equals("prefixWithColor"));
        String base = call.args().isEmpty() ? null : Value.string(call.args().getFirst());
        if (!prefixed || base == null) {
            return List.of();
        }
        List<String> ids = new ArrayList<>();
        for (String color : new GameCode(classes).enumNames(DYE_COLOR)) {
            ids.add(color + "_" + base);
        }
        return ids;
    }

    /**
     * The id an expression names: a string constant, or the first one found in the calls that build a key
     * ({@code EntityTypeIds.ZOMBIE} → {@code create("zombie")}). Registry keys ({@code Registries.X}) are skipped.
     */
    private String idOf(Value value, int depth) {
        if (depth > 6) {
            return null;
        }
        return switch (value) {
            case Value.Const(String s) -> s;
            case Value.Static(String owner, String name, String _) when !owner.equals(REGISTRIES) ->
                    idOf(classes.staticValue(owner, name), depth + 1);
            case Value.Call call -> {
                for (Value arg : call.args()) {
                    String id = idOf(arg, depth + 1);
                    if (id != null) {
                        yield id;
                    }
                }
                yield null;
            }
            case Value.New created -> {
                for (Value arg : created.args()) {
                    String id = idOf(arg, depth + 1);
                    if (id != null) {
                        yield id;
                    }
                }
                yield null;
            }
            default -> null;
        };
    }

    /**
     * The class a factory creates, if it extends {@code base}: a constructor reference ({@code Zombie::new}), a lambda
     * that calls {@code new}, or a helper that returns either ({@code boatFactory(() -> Items.OAK_BOAT)}).
     */
    private String createdClass(Value factory, String base, int depth) {
        if (depth > 4) {
            return null;
        }
        switch (factory) {
            case Value.Lambda lambda when lambda.name().equals("<init>") -> {
                return classes.extendsClass(lambda.owner(), base) ? lambda.owner() : null;
            }
            case Value.Lambda lambda -> {
                Interpreter.Facts facts = classes.facts(lambda.owner(), lambda.name(), lambda.descriptor());
                for (Value call : facts.calls()) {
                    if (call instanceof Value.New(String created, List<Value> _) && classes.extendsClass(created, base)) {
                        return created;
                    }
                }
                for (Value returned : facts.returns()) {
                    String found = createdClass(returned, base, depth + 1);
                    if (found != null) {
                        return found;
                    }
                }
                return null;
            }
            case Value.Call call -> {
                for (Value returned : classes.facts(call.owner(), call.name(), call.descriptor()).returns()) {
                    String found = createdClass(returned, base, depth + 1);
                    if (found != null) {
                        return found;
                    }
                }
                return null;
            }
            default -> {
                return null;
            }
        }
    }

    // --- walking the read methods ----------------------------------------------------------------------------------

    /** What a parameter or value of a method being walked stands for. */
    private sealed interface Bound {
    }

    /** The entity or block entity being read. */
    private enum This implements Bound {
        INSTANCE
    }

    /** An input: reading from it adds keys to {@code compound}. */
    private record Scope(NbtType.Compound compound) implements Bound {
    }

    /** A string the caller passed (a key handed to a helper). */
    private record Str(String value) implements Bound {
    }

    /**
     * An object built in the code being read, with what its constructor got: its fields can then be read back
     * ({@code new ConversionTracker(this, …, "InWaterTime", …)} keeps the key it later reads in a field).
     */
    private record Obj(String className, List<Bound> args) implements Bound {
    }

    private record Found(String owner, MethodModel method) {
    }

    /** One walk from the read method of the class {@code self}: calls on {@code this} dispatch on it. */
    private final class Walk {

        private final String self;
        private final Deque<String> stack = new ArrayDeque<>();

        Walk(String self) {
            this.self = self;
        }

        void method(String owner, MethodModel method, List<Bound> params, int depth) {
            String key = owner + "." + method.methodName().stringValue() + method.methodType().stringValue()
                    + signature(params);
            if (depth > MAX_DEPTH || stack.contains(key)) {
                return;
            }
            stack.push(key);
            try {
                body(classes.facts(owner, method), params, depth);
            } finally {
                stack.pop();
            }
        }

        private void body(Interpreter.Facts facts, List<Bound> params, int depth) {
            Set<Value> lambdas = Collections.newSetFromMap(new IdentityHashMap<>());
            for (Value value : facts.calls()) {
                switch (value) {
                    case Value.Call call -> call(call, facts.isSpecial(call), params, lambdas, depth);
                    case Value.New created -> created(created, params, lambdas, depth);
                    default -> {
                    }
                }
            }
        }

        private void call(Value.Call call, boolean special, List<Bound> params, Set<Value> lambdas, int depth) {
            Bound receiver = call.receiver() == null ? null : resolve(call.receiver(), params);
            if (receiver instanceof Scope(NbtType.Compound compound) && isInput(call.owner())) {
                read(compound, call, params);
                return;
            }
            if (receiver instanceof Scope scope && isLibrary(call.owner())) {
                // iterator(), forEach(c -> …), ifPresent(c -> …), stream().map(c -> …): lambdas get the input
                for (Value arg : call.args()) {
                    if (arg instanceof Value.Lambda lambda && lambdas.add(lambda)) {
                        lambda(lambda, scope, params, depth);
                    }
                }
                return;
            }
            List<Bound> args = new ArrayList<>();
            for (Value arg : call.args()) {
                args.add(resolve(arg, params));
                if (arg instanceof Value.Lambda lambda && !lambdas.contains(lambda) && captures(lambda, params)) {
                    lambdas.add(lambda);
                    lambda(lambda, null, params, depth);
                }
            }
            if (args.stream().noneMatch(Scope.class::isInstance) || isLibrary(call.owner())) {
                return;
            }
            String name = call.name();
            if (receiver != This.INSTANCE && call.receiver() != null
                    && (name.startsWith("load") || name.startsWith("save"))) {
                NbtType.Dispatch dispatch = classes.extendsClass(call.owner(), ENTITY) ? NbtType.Dispatch.ENTITY
                        : classes.extendsClass(call.owner(), BLOCK_ENTITY) ? NbtType.Dispatch.BLOCK_ENTITY : null;
                if (dispatch != null) {
                    // another entity's own data: a compound keyed by its id (Passengers)
                    scopes(args).forEach(compound -> compound.dispatch(dispatch));
                    return;
                }
            }
            Found target = receiver == This.INSTANCE && !special ? lookup(self, name, call.descriptor())
                    : receiver instanceof Obj(String className, List<Bound> _) && !special
                    ? lookup(className, name, call.descriptor())
                    : lookup(call.owner(), name, call.descriptor());
            if (target == null) {
                scopes(args).forEach(GameNbt.this::incomplete);
                return;
            }
            List<Bound> callee = new ArrayList<>();
            if (call.receiver() != null) {
                callee.add(receiver);
            }
            callee.addAll(args);
            method(target.owner(), target.method(), callee, depth + 1);
        }

        private void created(Value.New created, List<Bound> params, Set<Value> lambdas, int depth) {
            List<Bound> args = new ArrayList<>();
            for (Value arg : created.args()) {
                args.add(resolve(arg, params));
                if (arg instanceof Value.Lambda lambda && !lambdas.contains(lambda) && captures(lambda, params)) {
                    lambdas.add(lambda);
                    lambda(lambda, null, params, depth);
                }
            }
            if (args.stream().noneMatch(Scope.class::isInstance) || isLibrary(created.owner())) {
                return;
            }
            boolean any = false;
            for (MethodModel method : classes.methods(created.owner())) {
                if (method.methodName().equalsString("<init>")
                        && method.methodTypeSymbol().parameterCount() == args.size() && method.code().isPresent()) {
                    List<Bound> callee = new ArrayList<>();
                    callee.add(null);
                    callee.addAll(args);
                    method(created.owner(), method, callee, depth + 1);
                    any = true;
                }
            }
            if (!any) {
                scopes(args).forEach(GameNbt.this::incomplete);
            }
        }

        /** Walks a lambda's body: its captured values, then {@code functional} (the element it is handed) if known. */
        private void lambda(Value.Lambda lambda, Scope functional, List<Bound> params, int depth) {
            List<Bound> bound = new ArrayList<>();
            for (Value captured : lambda.captured()) {
                bound.add(resolve(captured, params));
            }
            if (functional != null) {
                bound.add(functional);
            }
            boolean onThis = !bound.isEmpty() && bound.getFirst() == This.INSTANCE && !lambda.name().startsWith("lambda$")
                    && !lambda.name().equals("<init>");
            Found target = onThis ? lookup(self, lambda.name(), lambda.descriptor())
                    : lookup(lambda.owner(), lambda.name(), lambda.descriptor());
            if (target == null) {
                scopes(bound).forEach(GameNbt.this::incomplete);
                return;
            }
            method(target.owner(), target.method(), bound, depth + 1);
        }

        private boolean captures(Value.Lambda lambda, List<Bound> params) {
            for (Value captured : lambda.captured()) {
                if (resolve(captured, params) instanceof Scope) {
                    return true;
                }
            }
            return false;
        }
    }

    /** The parameters of a call as a key: compounds by identity (their keys grow while they are read). */
    private static String signature(List<Bound> params) {
        StringBuilder key = new StringBuilder("(");
        for (Bound bound : params) {
            key.append(switch (bound) {
                case Scope(NbtType.Compound compound) -> "@" + System.identityHashCode(compound);
                case Str(String s) -> "'" + s + "'";
                case This _ -> "this";
                case Obj(String className, List<Bound> args) -> className + signature(args);
                case null -> "?";
            }).append(',');
        }
        return key.append(')').toString();
    }

    private static List<NbtType.Compound> scopes(List<Bound> bounds) {
        List<NbtType.Compound> found = new ArrayList<>();
        for (Bound bound : bounds) {
            if (bound instanceof Scope(NbtType.Compound compound)) {
                found.add(compound);
            }
        }
        return found;
    }

    private static boolean isInput(String owner) {
        return owner.equals(VALUE_INPUT) || owner.equals(VALUE_OUTPUT) || owner.endsWith("/TagValueInput")
                || owner.endsWith("/TagValueOutput");
    }

    /** Some key of {@code compound} could not be read, in the walk in progress (loading or saving). */
    private void incomplete(NbtType.Compound compound) {
        if (writing) {
            compound.writeIncomplete();
        } else {
            compound.incomplete();
        }
    }

    /** JDK classes and the input's own list types: handing an input to them reads nothing. */
    private static boolean isLibrary(String owner) {
        return owner.startsWith("java/") || owner.startsWith(VALUE_INPUT + "$") || owner.startsWith(VALUE_OUTPUT + "$")
                || owner.startsWith("com/google/")
                || owner.startsWith("it/unimi/");
    }

    /** A call on an input: a getter adds its key with the getter's type, {@code read} with the codec's. */
    private void read(NbtType.Compound compound, Value.Call call, List<Bound> params) {
        String name = call.name();
        List<Value> args = call.args();
        String key = args.isEmpty() ? null : key(args.getFirst(), params);
        NbtType.Kind kind = switch (name) {
            case "getBooleanOr", "putBoolean" -> NbtType.Kind.BOOLEAN;
            case "getByteOr", "putByte" -> NbtType.Kind.BYTE;
            case "getShortOr", "putShort" -> NbtType.Kind.SHORT;
            case "getInt", "getIntOr", "putInt" -> NbtType.Kind.INT;
            case "getLong", "getLongOr", "putLong" -> NbtType.Kind.LONG;
            case "getFloatOr", "putFloat" -> NbtType.Kind.FLOAT;
            case "getDoubleOr", "putDouble" -> NbtType.Kind.DOUBLE;
            case "getString", "getStringOr", "putString" -> NbtType.Kind.STRING;
            case "getIntArray", "putIntArray" -> NbtType.Kind.INT_ARRAY;
            default -> null;
        };
        if (kind != null) {
            put(compound, key, new NbtType.Scalar(kind, true));
            return;
        }
        switch (name) {
            case "read", "store", "storeNullable" -> {
                // read(key, codec), store(key, codec, value); read(mapCodec), store(mapCodec, value)
                boolean keyed = name.equals("read") ? args.size() == 2 : args.size() == 3;
                if (keyed) {
                    put(compound, key, convert(codecs.apply(args.get(1)), 0));
                } else if (!args.isEmpty() && Value.string(args.getFirst()) == null
                        && codecs.apply(args.getFirst()) instanceof CodecType.Record record) {
                    record.fields().forEach((field, type) -> put(compound, field, convert(type, 0)));
                } else {
                    incomplete(compound);
                }
            }
            case "list", "listOrEmpty" -> put(compound, key, args.size() == 2
                    ? new NbtType.ListOf(convert(codecs.apply(args.get(1)), 0), true) : NbtType.ANY);
            case "child", "childOrEmpty", "childrenList", "childrenListOrEmpty" -> resolve(call, params);
            case "lookup", "discard", "isEmpty", "buildResult" -> {
            }
            default -> {
                if (key != null) {
                    put(compound, key, NbtType.ANY);
                }
            }
        }
    }

    private void put(NbtType.Compound compound, String key, NbtType type) {
        if (key == null) {
            incomplete(compound);
        } else if (writing) {
            compound.putWritten(key, type);
        } else {
            compound.put(key, type);
        }
    }

    /** The key a value names: a constant, or a string the caller handed in. */
    private String key(Value value, List<Bound> params) {
        return resolve(value, params) instanceof Str(String s) ? s : null;
    }

    /**
     * What {@code value} stands for in the method being walked: an input (a parameter, a child compound, an element of
     * a child list, or what an iterator or optional over one gives), {@code this}, a string, or null.
     */
    private Bound resolve(Value value, List<Bound> params) {
        return resolve(value, params, 0);
    }

    private Bound resolve(Value value, List<Bound> params, int depth) {
        if (depth > 12) {
            return null;
        }
        switch (value) {
            case Value.Param(int index) -> {
                return index < params.size() ? params.get(index) : null;
            }
            case Value.Const(String s) -> {
                return new Str(s);
            }
            case Value.Static(String owner, String name, String descriptor) when descriptor.equals("Ljava/lang/String;") -> {
                String s = Value.string(classes.staticValue(owner, name));
                return s == null ? null : new Str(s);
            }
            case Value.New created -> {
                List<Bound> args = new ArrayList<>();
                for (Value arg : created.args()) {
                    args.add(resolve(arg, params, depth + 1));
                }
                return new Obj(created.owner(), args);
            }
            case Value.Field(Value receiver, String owner, String name) -> {
                return field(resolve(receiver, params, depth + 1), owner, name, depth);
            }
            case Value.Call call when writing && call.receiver() == null && isInput(call.owner())
                    && call.name().startsWith("create") -> {
                // TagValueOutput.createWithContext(…): the output the saved data goes to
                return outputRoot == null ? null : new Scope(outputRoot);
            }
            case Value.Call call when isInput(call.owner()) && call.receiver() != null -> {
                if (!(resolve(call.receiver(), params, depth + 1) instanceof Scope(NbtType.Compound parent))) {
                    return null;
                }
                String key = call.args().isEmpty() ? null : key(call.args().getFirst(), params);
                boolean list = call.name().startsWith("childrenList");
                if (!list && !call.name().startsWith("child")) {
                    return null;
                }
                if (key == null) {
                    incomplete(parent);
                    return null;
                }
                return new Scope(child(parent, key, list));
            }
            case Value.Call call when call.receiver() != null && isLibrary(call.owner()) -> {
                Bound receiver = resolve(call.receiver(), params, depth + 1);
                return receiver instanceof Scope ? receiver : null;
            }
            case Value.Call call when call.receiver() == null && call.owner().equals("java/util/Objects")
                    && !call.args().isEmpty() -> {
                Bound first = resolve(call.args().getFirst(), params, depth + 1);
                return first instanceof Scope ? first : null;
            }
            default -> {
                return null;
            }
        }
    }

    /**
     * What the field {@code owner.name} of {@code receiver} holds: the value a constructor of its class stores there,
     * read with the constructor's arguments when the object was built in the code being read.
     */
    private Bound field(Bound receiver, String owner, String name, int depth) {
        List<Bound> args = receiver instanceof Obj(String _, List<Bound> known) ? known : null;
        if (receiver != This.INSTANCE && args == null) {
            return null;
        }
        String className = owner;
        for (int up = 0; className != null && up < 16; up++) {
            for (MethodModel method : classes.methods(className)) {
                if (!method.methodName().equalsString("<init>")) {
                    continue;
                }
                Value stored = classes.facts(className, method).fields().get(name);
                if (stored == null) {
                    continue;
                }
                List<Bound> params = new ArrayList<>();
                params.add(receiver);
                boolean matches = args != null && method.methodTypeSymbol().parameterCount() == args.size();
                if (matches) {
                    params.addAll(args);
                }
                Bound found = resolve(stored, params, depth + 1);
                if (found != null) {
                    return found;
                }
            }
            className = classes.superclass(className).orElse(null);
        }
        return null;
    }

    /** The compound under {@code key} (or the element compound of the list under it), created on first use. */
    private NbtType.Compound child(NbtType.Compound parent, String key, boolean list) {
        NbtType existing = parent.field(key);
        if (list && existing instanceof NbtType.ListOf(NbtType.Compound element, boolean _)) {
            return element;
        }
        if (!list && existing instanceof NbtType.Compound compound) {
            return compound;
        }
        NbtType.Compound created = new NbtType.Compound(true, true);
        NbtType type = list ? new NbtType.ListOf(created, true) : created;
        if (existing == null && writing) {
            parent.putWritten(key, type);
            return created;
        }
        if (existing == null || existing instanceof NbtType.Any) {
            parent.fields().put(key, type);
            return created;
        }
        // read both ways: keep the first, the second reads nothing we can check
        incomplete(created);
        return created;
    }

    /** The method {@code name} with {@code descriptor} that {@code className} runs: its own, a superclass' or a default. */
    private Found lookup(String className, String name, String descriptor) {
        Deque<String> queue = new ArrayDeque<>();
        Set<String> seen = new HashSet<>();
        queue.add(className);
        boolean abstractFound = false;
        while (!queue.isEmpty()) {
            String current = queue.poll();
            if (!seen.add(current)) {
                continue;
            }
            for (MethodModel method : classes.methods(current)) {
                if (method.methodName().equalsString(name) && method.methodType().equalsString(descriptor)) {
                    if (method.code().isPresent()) {
                        return new Found(current, method);
                    }
                    abstractFound = true;
                }
            }
            if (!abstractFound) {
                classes.superclass(current).ifPresent(queue::add);
            }
            queue.addAll(classes.interfaces(current));
        }
        return null;
    }

    /**
     * The forms of a codec that takes either: compounds merged into one (a value may mix keys of both), any form
     * dropped; one form is that form.
     */
    private NbtType union(List<CodecType> members, int depth) {
        List<NbtType> forms = new ArrayList<>();
        NbtType.Compound merged = null;
        for (CodecType member : members) {
            NbtType form = convert(member, depth + 1);
            if (form instanceof NbtType.Any) {
                continue;
            }
            if (form instanceof NbtType.Compound compound) {
                if (merged == null) {
                    merged = compound;
                    forms.add(compound);
                } else if (merged != compound) {
                    NbtType.Compound both = new NbtType.Compound(false, false);
                    both.addAll(merged);
                    both.addAll(compound);
                    forms.set(forms.indexOf(merged), both);
                    merged = both;
                }
                continue;
            }
            if (!forms.contains(form)) {
                forms.add(form);
            }
        }
        return forms.isEmpty() ? NbtType.ANY : forms.size() == 1 ? forms.getFirst() : new NbtType.OneOf(forms);
    }

    /** What a codec reads, as NBT; records become compounds that are never complete (codecs may take other forms). */
    private NbtType convert(CodecType type, int depth) {
        // Cycles end at the records, keyed maps and dispatches cached below, so depth is only a safety net. Kept high:
        // a compound converted at the limit is cached with ANY fields and shared by every other place that reads it
        // (item components first reached through container → item → components → tool → rules).
        if (depth > 256) {
            return NbtType.ANY;
        }
        NbtType done = converted.get(type);
        if (done != null) {
            return done;
        }
        return switch (type) {
            case CodecType.Record record -> {
                NbtType.Compound compound = new NbtType.Compound(false, false);
                converted.put(record, compound);
                record.fields().forEach((field, value) -> compound.put(field, convert(value, depth + 1)));
                yield compound;
            }
            case CodecType.Text _ -> NbtType.TEXT;
            case CodecType.Ref(String kind, boolean _, boolean _) -> new NbtType.Ref(kind);
            case CodecType.ListOf(CodecType element) -> new NbtType.ListOf(convert(element, depth + 1), false);
            case CodecType.MapOf(CodecType value) -> new NbtType.MapOf(convert(value, depth + 1));
            case CodecType.KeyedMap(CodecType.Ref keys, CodecType _) when keys.kind().equals(DATA_COMPONENT_TYPE)
                    && !components().isEmpty() -> {
                // components by name (block entity components, item predicates): each read by its own codec
                NbtType.Compound compound = new NbtType.Compound(false, false);
                converted.put(type, compound);
                components().forEach((name, codec) -> compound.put(name, convert(codec, depth + 1)));
                yield compound;
            }
            // one codec for every key (debug_stick_state: block → property name)
            case CodecType.KeyedMap(CodecType.Ref _, CodecType values) when values != null ->
                    new NbtType.MapOf(convert(values, depth + 1));
            case CodecType.KeyedMap(CodecType.Ref keys, CodecType _)
                    when !variants().getOrDefault(keys.kind(), Map.of()).isEmpty() -> {
                // entries by type (component predicates of a lock or item predicate): each read by its type's codec
                NbtType.Compound compound = new NbtType.Compound(false, false);
                converted.put(type, compound);
                variants().get(keys.kind()).forEach((id, codec) -> compound.put(
                        id.startsWith("minecraft:") ? id.substring("minecraft:".length()) : id, convert(codec, depth + 1)));
                yield compound;
            }
            case CodecType.KeyedMap _ -> new NbtType.MapOf(NbtType.ANY);
            case CodecType.Dispatch(String key, CodecType keyType) -> {
                // an object naming its type ({id: "minecraft:stone"}, a particle's {type: …}); the rest is open
                NbtType.Compound compound = new NbtType.Compound(false, false);
                converted.put(type, compound);
                compound.put(key, convert(keyType, depth + 1));
                yield compound;
            }
            case CodecType.Union(List<CodecType> members) -> union(members, depth);
            case CodecType.Plain plain -> switch (plain.types()) {
                case Shape.NUMBER -> new NbtType.Scalar(NbtType.Kind.NUMBER, false);
                case Shape.BOOLEAN -> new NbtType.Scalar(NbtType.Kind.BOOLEAN, false);
                case Shape.STRING -> new NbtType.Scalar(NbtType.Kind.STRING, false);
                default -> NbtType.ANY;
            };
            default -> NbtType.ANY;
        };
    }
}
