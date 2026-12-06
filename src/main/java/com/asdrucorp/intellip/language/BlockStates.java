package com.asdrucorp.intellip.language;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

/**
 * The properties of every block, from the data generator's {@code reports/blocks.json}: block id to property name to
 * allowed values ({@code minecraft:oak_stairs -> {facing: [north, south, west, east], half: [top, bottom], …}}).
 * Blocks without properties are known too, with no properties. Empty when the report is missing: nothing is then
 * completed or checked.
 */
public final class BlockStates {

    public static final BlockStates EMPTY = new BlockStates(Map.of());

    private final Map<String, Map<String, List<String>>> blocks;
    private volatile Map<String, List<String>> union;

    public BlockStates(Map<String, Map<String, List<String>>> blocks) {
        this.blocks = Map.copyOf(blocks);
    }

    /**
     * Parses {@code blocks.json}: {@code {"minecraft:oak_stairs": {"properties": {"facing": ["north", …]}, "states": […]}}}.
     * The (large) {@code states} list is not read.
     */
    public static BlockStates fromReport(JsonObject report) {
        Map<String, Map<String, List<String>>> result = new LinkedHashMap<>();
        for (Map.Entry<String, JsonElement> block : report.entrySet()) {
            Map<String, List<String>> properties = new LinkedHashMap<>();
            if (block.getValue().isJsonObject() && block.getValue().getAsJsonObject().has("properties")) {
                for (Map.Entry<String, JsonElement> property
                        : block.getValue().getAsJsonObject().getAsJsonObject("properties").entrySet()) {
                    List<String> values = new ArrayList<>();
                    property.getValue().getAsJsonArray().forEach(value -> values.add(value.getAsString()));
                    properties.put(property.getKey(), List.copyOf(values));
                }
            }
            result.put(RegistryData.normalize(block.getKey()), Map.copyOf(properties));
        }
        return new BlockStates(result);
    }

    public boolean isEmpty() {
        return blocks.isEmpty();
    }

    /** Whether the report knows this block (with or without namespace). */
    public boolean knows(String block) {
        return blocks.containsKey(RegistryData.normalize(block));
    }

    /** The block's properties and their values, empty for an unknown block. */
    public Map<String, List<String>> properties(String block) {
        return blocks.getOrDefault(RegistryData.normalize(block), Map.of());
    }

    /**
     * Every property of any block with the values any block gives it: what a tag ({@code #minecraft:logs[axis=y]}) may
     * carry, since the IDE does not know the blocks inside the tag.
     */
    public Map<String, List<String>> anyBlock() {
        Map<String, List<String>> result = union;
        if (result == null) {
            Map<String, TreeSet<String>> merged = new LinkedHashMap<>();
            blocks.values().forEach(properties -> properties.forEach(
                    (name, values) -> merged.computeIfAbsent(name, _ -> new TreeSet<>()).addAll(values)));
            Map<String, List<String>> built = new LinkedHashMap<>();
            merged.forEach((name, values) -> built.put(name, List.copyOf(values)));
            union = result = Map.copyOf(built);
        }
        return result;
    }

    /** Message for a property {@code block} does not have; {@code allowed} are the names it does have. */
    public static String unknownProperty(String block, Map<String, List<String>> allowed, String name) {
        StringBuilder message = new StringBuilder(block == null ? "No block" : "Block " + block).append(" has no property '")
                .append(name).append("'");
        Typos.closest(name, List.copyOf(allowed.keySet()))
                .ifPresent(best -> message.append(", did you mean '").append(best).append("'?"));
        return message.toString();
    }

    /** Message for a value {@code property} does not take; {@code values} are the ones it does. */
    public static String unknownValue(String property, List<String> values, String value) {
        StringBuilder message = new StringBuilder("Property '").append(property).append("' does not take '")
                .append(value).append("'");
        Typos.closest(value, values).ifPresentOrElse(
                best -> message.append(", did you mean '").append(best).append("'?"),
                () -> message.append(", expected one of: ").append(String.join(", ", values.stream().limit(8).toList()))
                        .append(values.size() > 8 ? ", …" : ""));
        return message.toString();
    }
}
