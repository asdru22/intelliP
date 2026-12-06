package com.asdrucorp.intellip.language.json;

import com.asdrucorp.intellip.language.RegistryData;
import com.asdrucorp.intellip.language.json.JsonNode.ObjectNode;
import com.asdrucorp.intellip.language.json.JsonNode.StringNode;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.List;

/**
 * The key an object names its own type with, which splits a {@link Shape} into variants. Minecraft's codecs dispatch on
 * {@code type} almost everywhere; older versions used {@code function} (loot functions) and {@code condition}
 * (predicates), and advancement criteria use {@code trigger}. The first of these keys with a string value wins.
 */
final class Discriminators {

    static final List<String> KEYS = List.of("type", "function", "trigger", "condition");

    private Discriminators() {
    }

    /**
     * The variant key of a vanilla object by the first of {@code keys} it names a type with: {@link #KEYS}, then the
     * keys the game's dispatching codecs use ({@code processor_type}, {@code predicate_type}).
     */
    static String of(JsonObject object, List<String> keys) {
        for (String key : keys) {
            JsonElement value = object.get(key);
            if (value != null && value.isJsonPrimitive() && value.getAsJsonPrimitive().isString()) {
                return variantKey(key, value.getAsString());
            }
        }
        return null;
    }

    /** The variant key of an object being edited, or null. */
    static String of(ObjectNode object) {
        String key = keyOf(object);
        return key != null && object.get(key) instanceof StringNode string ? variantKey(key, string.value()) : null;
    }

    /** The key {@code object} names its type with, or null. */
    static String keyOf(ObjectNode object) {
        for (String key : KEYS) {
            if (object.get(key) instanceof StringNode string && !string.value().isEmpty()) {
                return key;
            }
        }
        return null;
    }

    static String variantKey(String key, String value) {
        return key + "=" + (value.isEmpty() ? value : RegistryData.normalize(value));
    }

    /** {@code type=minecraft:item -> type}. */
    static String keyOf(String variantKey) {
        return variantKey.substring(0, variantKey.indexOf('='));
    }

    /** {@code type=minecraft:item -> minecraft:item}. */
    static String valueOf(String variantKey) {
        return variantKey.substring(variantKey.indexOf('=') + 1);
    }
}
