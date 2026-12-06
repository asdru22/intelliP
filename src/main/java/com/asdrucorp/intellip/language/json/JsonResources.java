package com.asdrucorp.intellip.language.json;

import com.asdrucorp.intellip.language.BlockStates;
import com.asdrucorp.intellip.language.DataPackContents;
import com.asdrucorp.intellip.language.RegistryData;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

/**
 * What JSON support knows about one Minecraft version beyond its data pack files: the registries of
 * {@code registries.json} and the {@link JsonSchema} learned from the vanilla data pack. Immutable; shared by every
 * JSON file of the version.
 */
public final class JsonResources {

    public static final JsonResources EMPTY = new JsonResources(RegistryData.EMPTY, JsonSchema.EMPTY);

    private final RegistryData registries;
    private final JsonSchema schema;
    private final DataPackContents vanillaAssets;
    private final BlockStates blocks;
    private final SchemaHistory history;
    private List<String> translationKeys = List.of();
    private final ConcurrentMap<String, Set<String>> entrySets = new ConcurrentHashMap<>();

    public JsonResources(RegistryData registries, JsonSchema schema) {
        this(registries, schema, DataPackContents.EMPTY);
    }

    /** @param vanillaAssets the client jar's resource pack files, relative to {@code assets/}; empty without it */
    public JsonResources(RegistryData registries, JsonSchema schema, DataPackContents vanillaAssets) {
        this(registries, schema, vanillaAssets, BlockStates.EMPTY);
    }

    /** @param blocks the properties of every block, to complete and check block states; empty without the report */
    public JsonResources(RegistryData registries, JsonSchema schema, DataPackContents vanillaAssets, BlockStates blocks) {
        this(registries, schema, vanillaAssets, blocks, SchemaHistory.NONE);
    }

    /** @param history what changed since an older cached version; {@link SchemaHistory#NONE} without one */
    public JsonResources(RegistryData registries, JsonSchema schema, DataPackContents vanillaAssets, BlockStates blocks,
                         SchemaHistory history) {
        this.history = history;
        this.blocks = blocks;
        this.registries = registries;
        this.schema = schema;
        this.vanillaAssets = vanillaAssets;
    }

    /** The same, offering {@code keys} (the client jar's {@code en_us.json}) wherever a text names a translation. */
    public JsonResources withTranslationKeys(List<String> keys) {
        JsonResources copy = new JsonResources(registries, schema, vanillaAssets, blocks, history);
        copy.translationKeys = List.copyOf(keys);
        return copy;
    }

    /** The vanilla translation keys, sorted; empty without the client jar. */
    public List<String> translationKeys() {
        return translationKeys;
    }

    /** The vanilla resource pack files of the client jar, relative to {@code assets/}. */
    public DataPackContents vanillaAssets() {
        return vanillaAssets;
    }

    /**
     * Every entry of {@code registry}: from {@code registries.json}, else the types of the schema's variant table of that
     * id (types the game keeps in an id mapper, {@code mapper:item_models}).
     */
    public List<String> entries(String registry) {
        List<String> entries = registries.entries(registry);
        if (!entries.isEmpty()) {
            return entries;
        }
        Map<String, Shape> table = schema.tables().get(registry);
        return table == null ? List.of() : table.keySet().stream().sorted().toList();
    }

    /** What changed since an older version, for completion details and removed keys. */
    public SchemaHistory history() {
        return history;
    }

    public BlockStates blocks() {
        return blocks;
    }

    public RegistryData registries() {
        return registries;
    }

    public JsonSchema schema() {
        return schema;
    }

    /** Whether {@code id} (with namespace) is an entry of {@code registry}. */
    boolean isEntry(String registry, String id) {
        return entrySets.computeIfAbsent(registry, r -> new HashSet<>(entries(r))).contains(id);
    }
}
