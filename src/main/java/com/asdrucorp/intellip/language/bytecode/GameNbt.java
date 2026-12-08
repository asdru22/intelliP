package com.asdrucorp.intellip.language.bytecode;

import com.asdrucorp.intellip.language.nbt.NbtSchemas;
import com.asdrucorp.intellip.language.nbt.NbtType;

import java.lang.classfile.MethodModel;
import java.lang.reflect.AccessFlag;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Reads, from the game's code, which NBT keys each entity and block entity reads. There is no report and no codec for a
 * whole entity: an entity reads its NBT in {@code load(ValueInput)} and {@code readAdditionalSaveData(ValueInput)}
 * ({@code input.getBooleanOr("NoAI", false)}, {@code input.read("Brain", Brain.Packed.CODEC)}), a block entity in
 * {@code loadAdditional(ValueInput)}. A facade over one part per job:
 *
 * <ul>
 *   <li>{@link EntityRegistrations}: each entity's and block entity's class from its type registration.</li>
 *   <li>{@link NbtWalk}: walks the load (and save) methods of a class, adding the keys it reads to compounds.</li>
 *   <li>{@link CodecToNbt}: what a codec handed to {@code read} reads, as NBT ({@link GameCodecs}).</li>
 * </ul>
 *
 * <p>Best effort: a key computed at run time, or an input handed to code that cannot be read (an interface method, a
 * class outside the jar), marks that compound incomplete, and unknown keys are then not worth a warning. An input handed
 * to another entity's {@code load} ({@code Passengers}) marks that compound as a whole entity, keyed by its {@code id}.
 */
public final class GameNbt {

    static final String VALUE_INPUT = "net/minecraft/world/level/storage/ValueInput";
    static final String VALUE_OUTPUT = "net/minecraft/world/level/storage/ValueOutput";
    static final String ENTITY = "net/minecraft/world/entity/Entity";
    static final String BLOCK_ENTITY = "net/minecraft/world/level/block/entity/BlockEntity";
    private static final String NBT_PREDICATE = "net/minecraft/advancements/predicates/NbtPredicate";
    private static final String ENTITY_TYPE = "net/minecraft/world/entity/EntityType";
    private static final String LOAD_DESCRIPTOR = "(L" + VALUE_INPUT + ";)V";

    private final ClassIndex classes;
    private final CodecToNbt codecs;

    private GameNbt(ClassIndex classes) {
        this.classes = classes;
        this.codecs = new CodecToNbt(classes);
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

    private NbtSchemas readAll() {
        EntityRegistrations registrations = EntityRegistrations.read(classes);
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

    /** What every entity reads, whatever its type: the static helpers of {@code EntityType} that take a value input. */
    private NbtType.Compound readCommonEntityKeys() {
        NbtType.Compound common = new NbtType.Compound(true, true);
        for (MethodModel method : classes.methods(ENTITY_TYPE)) {
            if (method.flags().has(AccessFlag.STATIC) && method.methodType().stringValue().contains(VALUE_INPUT)) {
                List<NbtWalk.Bound> params = new ArrayList<>();
                for (var parameter : method.methodTypeSymbol().parameterList()) {
                    params.add(parameter.descriptorString().contains(VALUE_INPUT) ? new NbtWalk.Scope(common) : null);
                }
                NbtWalk.loading(classes, codecs, ENTITY_TYPE).method(ENTITY_TYPE, method, params, 0);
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
        NbtWalk.Found found = NbtWalk.lookup(classes, owner, method, descriptor);
        if (found == null) {
            root.writeIncomplete();
            return;
        }
        List<NbtWalk.Bound> params = new ArrayList<>();
        params.add(NbtWalk.This.INSTANCE);
        if (!found.method().flags().has(AccessFlag.STATIC)) {
            params.add(null);
        }
        NbtWalk.saving(classes, codecs, self, root).method(found.owner(), found.method(), params, 0);
    }

    /** The compound {@code self.<method>(ValueInput)} reads. */
    private NbtType.Compound read(String self, String method) {
        NbtType.Compound root = new NbtType.Compound(true, true);
        NbtWalk.Found found = NbtWalk.lookup(classes, self, method, LOAD_DESCRIPTOR);
        if (found == null) {
            root.incomplete();
            return root;
        }
        NbtWalk.loading(classes, codecs, self).method(found.owner(), found.method(),
                List.of(NbtWalk.This.INSTANCE, new NbtWalk.Scope(root)), 0);
        return root;
    }
}
