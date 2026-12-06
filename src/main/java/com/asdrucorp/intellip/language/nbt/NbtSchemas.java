package com.asdrucorp.intellip.language.nbt;

import com.asdrucorp.intellip.language.RegistryData;
import com.asdrucorp.intellip.language.snbt.SnbtNode;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The NBT every entity and block entity reads, as the game's code reads it
 * ({@link com.asdrucorp.intellip.language.bytecode.GameNbt}), by id ({@code minecraft:zombie}, {@code minecraft:chest}).
 * Empty when the game's code could not be read: then nothing is completed or checked.
 *
 * <p>Holds each entity type's compound (common keys such as {@code id} and {@code Passengers} included), each block
 * entity type's compound, and the block entity type of each block that has one ({@code minecraft:furnace} →
 * {@code minecraft:furnace}), as far as the game's registrations name the blocks.
 */
public final class NbtSchemas {

    public static final NbtSchemas EMPTY = new NbtSchemas(Map.of(), Map.of(), Map.of());

    private final Map<String, NbtType.Compound> entities;
    private final Map<String, NbtType.Compound> blockEntities;
    private final Map<String, String> blocks;
    private NbtType.Compound anyEntity;
    private NbtType.Compound anyBlockEntity;

    public NbtSchemas(Map<String, NbtType.Compound> entities, Map<String, NbtType.Compound> blockEntities,
                      Map<String, String> blocks) {
        this.entities = Collections.unmodifiableMap(new LinkedHashMap<>(entities));
        this.blockEntities = Collections.unmodifiableMap(new LinkedHashMap<>(blockEntities));
        this.blocks = Collections.unmodifiableMap(new LinkedHashMap<>(blocks));
    }

    public Map<String, NbtType.Compound> entities() {
        return entities;
    }

    public Map<String, NbtType.Compound> blockEntities() {
        return blockEntities;
    }

    public Map<String, String> blocks() {
        return blocks;
    }

    public boolean isEmpty() {
        return entities.isEmpty() && blockEntities.isEmpty();
    }

    /** The compound of the entity type {@code id} (namespace optional), or null when unknown. */
    public NbtType.Compound entity(String id) {
        return id == null ? null : entities.get(RegistryData.normalize(id));
    }

    /** The compound of the block entity of the block {@code id} (namespace optional), or null when it has none known. */
    public NbtType.Compound blockEntityOf(String block) {
        if (block == null) {
            return null;
        }
        String id = RegistryData.normalize(block);
        String type = blocks.get(id);
        return blockEntities.get(type != null ? type : id);
    }

    /** Every key of any entity, for completion where the entity is not known; never complete. */
    public synchronized NbtType.Compound anyEntity() {
        if (anyEntity == null) {
            anyEntity = merged(entities);
        }
        return anyEntity;
    }

    /** Every key of any block entity, for completion where the block is not known; never complete. */
    public synchronized NbtType.Compound anyBlockEntity() {
        if (anyBlockEntity == null) {
            anyBlockEntity = merged(blockEntities);
        }
        return anyBlockEntity;
    }

    /**
     * What a compound that names its own {@code id} holds: for an entity or block entity compound ({@code Passengers}
     * elements), the compound of the id {@code node} names; otherwise {@code compound} itself.
     */
    public NbtType.Compound resolve(NbtType.Compound compound, SnbtNode node) {
        if (compound.dispatch() == null) {
            return compound;
        }
        String id = node instanceof SnbtNode.Compound object && object.entry("id") != null
                && object.entry("id").value() instanceof SnbtNode.Text text ? text.value() : null;
        return resolve(compound, id);
    }

    /** Like {@link #resolve(NbtType.Compound, SnbtNode)} for a compound whose {@code id} is {@code id} (null if none). */
    public NbtType.Compound resolve(NbtType.Compound compound, String id) {
        if (compound.dispatch() == null) {
            return compound;
        }
        NbtType.Compound found = compound.dispatch() == NbtType.Dispatch.ENTITY ? entity(id)
                : id == null ? null : blockEntities.get(RegistryData.normalize(id));
        if (found != null) {
            return found;
        }
        return compound.dispatch() == NbtType.Dispatch.ENTITY ? anyEntity() : anyBlockEntity();
    }

    private static NbtType.Compound merged(Map<String, NbtType.Compound> all) {
        NbtType.Compound union = new NbtType.Compound(false, true);
        all.values().forEach(union::addAll);
        union.incomplete();
        union.writeIncomplete();
        union.writeOnly().clear();
        return union;
    }
}
