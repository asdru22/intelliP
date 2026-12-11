package com.asdrucorp.intellip.language;

import com.asdrucorp.intellip.language.json.JsonSchema;
import com.asdrucorp.intellip.language.json.Shape;

import java.util.ArrayList;
import java.util.List;

/**
 * How a version's loot tables name a loot entry's functions: the key of the list ({@code modifier} in 26.x,
 * {@code functions} before) and the key each function names its type with ({@code type} in 26.x, {@code function}
 * before). Read from the learned schema, never from a table of versions.
 *
 * @param modifiersKey the loot entry's key holding its functions
 * @param typeKey      the key a function names its type with
 */
public record LootTableFormat(String modifiersKey, String typeKey) {

    /** The format of 26.x, used when the schema says nothing (bundled grammar). */
    public static final LootTableFormat CURRENT = new LootTableFormat("modifier", "type");
    /** The format before 26.x. */
    public static final LootTableFormat LEGACY = new LootTableFormat("functions", "function");

    private static final String ITEM_ENTRY = "minecraft:item";

    /**
     * The format {@code schema} learned: the item entry from the game's codec (variant table of
     * {@code minecraft:loot_pool_entry_type}), else from vanilla loot tables ({@code pools[].entries[]}).
     */
    public static LootTableFormat of(JsonSchema schema) {
        for (Shape entry : itemEntries(schema)) {
            for (LootTableFormat format : List.of(CURRENT, LEGACY)) {
                Shape list = entry.fields().get(format.modifiersKey());
                if (list != null) {
                    return new LootTableFormat(format.modifiersKey(), typeKey(list.items(), format.typeKey()));
                }
            }
        }
        return CURRENT;
    }

    private static List<Shape> itemEntries(JsonSchema schema) {
        List<Shape> entries = new ArrayList<>();
        Shape fromCodec = schema.variant("minecraft:loot_pool_entry_type", ITEM_ENTRY);
        if (fromCodec != null) {
            entries.add(fromCodec);
        }
        // learned objects with a type key keep their fields in variants (type=minecraft:entity)
        for (Shape pools : field(schema.root("minecraft:loot_table"), "pools")) {
            for (Shape poolEntries : field(pools.items(), "entries")) {
                Shape entry = poolEntries.items();
                if (entry != null) {
                    entry.variants().forEach((type, shape) -> {
                        if (type.endsWith("=" + ITEM_ENTRY)) {
                            entries.add(shape);
                        }
                    });
                    entries.add(entry);
                }
            }
        }
        return entries;
    }

    /** The shapes of {@code key} in objects of {@code shape}, its own fields first, then each variant's. */
    private static List<Shape> field(Shape shape, String key) {
        List<Shape> found = new ArrayList<>();
        if (shape == null) {
            return found;
        }
        if (shape.fields().get(key) != null) {
            found.add(shape.fields().get(key));
        }
        for (Shape variant : shape.variants().values()) {
            if (variant.fields().get(key) != null) {
                found.add(variant.fields().get(key));
            }
        }
        return found;
    }

    /** The key functions name their type with: the codec's dispatch key, else the key vanilla's functions split by. */
    private static String typeKey(Shape function, String fallback) {
        if (function == null) {
            return fallback;
        }
        if (function.dispatchKey() != null) {
            return function.dispatchKey();
        }
        for (String type : function.variants().keySet()) {
            int equals = type.indexOf('=');
            if (equals > 0) {
                return type.substring(0, equals);
            }
        }
        for (String key : List.of(CURRENT.typeKey(), LEGACY.typeKey())) {
            if (function.fields().containsKey(key)) {
                return key;
            }
        }
        return fallback;
    }
}
