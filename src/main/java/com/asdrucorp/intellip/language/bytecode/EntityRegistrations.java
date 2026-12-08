package com.asdrucorp.intellip.language.bytecode;

import com.asdrucorp.intellip.language.RegistryData;

import java.lang.classfile.Attributes;
import java.lang.reflect.AccessFlag;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The classes the game's registrations name: each entity type's class from its {@code EntityType} registration
 * ({@code register(EntityTypeIds.ZOMBIE, EntityType.Builder.of(Zombie::new, …))}; a {@code createNothing} type by its
 * field's generic type), each block entity type's class and blocks from its {@code BlockEntityType} registration
 * ({@code register(BlockEntityTypeIds.FURNACE, FurnaceBlockEntity::new, Blocks.FURNACE)}, colored blocks per dye).
 */
final class EntityRegistrations {

    private static final String ENTITY_BUILDER = "net/minecraft/world/entity/EntityType$Builder";
    private static final String BLOCK_ENTITY_SUPPLIER = "BlockEntityType$BlockEntitySupplier";
    private static final String BLOCK = "Lnet/minecraft/world/level/block/Block;";
    private static final String COLOR_COLLECTION = "net/minecraft/world/level/block/ColorCollection";
    private static final String DYE_COLOR = "net/minecraft/world/item/DyeColor";
    private static final String REGISTRIES = "net/minecraft/core/registries/Registries";

    private final ClassIndex classes;
    private final Map<String, String> entityClasses = new LinkedHashMap<>();
    private final Map<String, String> blockEntityClasses = new LinkedHashMap<>();
    private final Map<String, String> blocks = new LinkedHashMap<>();

    private EntityRegistrations(ClassIndex classes) {
        this.classes = classes;
    }

    /** Reads the static initializers that register entity types and block entity types. */
    static EntityRegistrations read(ClassIndex classes) {
        EntityRegistrations found = new EntityRegistrations(classes);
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
                        found.entity(call, className, fields.get(call));
                    }
                    if (blockEntities) {
                        found.blockEntity(call);
                    }
                }
            }
        }
        return found;
    }

    /** Entity type id to entity class. */
    Map<String, String> entityClasses() {
        return entityClasses;
    }

    /** Block entity type id to block entity class. */
    Map<String, String> blockEntityClasses() {
        return blockEntityClasses;
    }

    /** Block id to the block entity type id it has. */
    Map<String, String> blocks() {
        return blocks;
    }

    /** {@code register(EntityTypeIds.ZOMBIE, EntityType.Builder.of(Zombie::new, MobCategory.MONSTER)…)}. */
    private void entity(Value.Call call, String owner, String field) {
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
                ? createdClass(of.args().getFirst(), GameNbt.ENTITY, 0) : null;
        if (entityClass == null && field != null) {
            entityClass = declaredClass(owner, field);
        }
        if (entityClass != null) {
            entityClasses.putIfAbsent(RegistryData.normalize(id), entityClass);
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
        if (!classes.extendsClass(declared, GameNbt.ENTITY)) {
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
    private void blockEntity(Value.Call call) {
        if (!call.descriptor().contains(BLOCK_ENTITY_SUPPLIER) || call.args().size() < 2) {
            return;
        }
        String id = idOf(call.args().getFirst(), 0);
        Value supplier = call.args().stream().filter(arg -> arg instanceof Value.Lambda).findFirst().orElse(null);
        String blockEntityClass = supplier == null ? null : createdClass(supplier, GameNbt.BLOCK_ENTITY, 0);
        if (id == null || blockEntityClass == null) {
            return;
        }
        String type = RegistryData.normalize(id);
        blockEntityClasses.putIfAbsent(type, blockEntityClass);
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
}
