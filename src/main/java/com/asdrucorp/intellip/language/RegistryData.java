package com.asdrucorp.intellip.language;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Registry contents from the data generator's {@code reports/registries.json}: registry id to entry ids,
 * for example {@code minecraft:item -> [minecraft:stone, ...]}.
 */
public record RegistryData(Map<String, List<String>> registries) {

    public static final RegistryData EMPTY = new RegistryData(Map.of());

    public RegistryData {
        registries = Map.copyOf(registries);
    }

    public List<String> entries(String registry) {
        return registries.getOrDefault(normalize(registry), List.of());
    }

    /** Parses the {@code registries.json} report: {@code {"minecraft:item": {"entries": {"minecraft:air": {...}}}}}. */
    public static RegistryData fromReport(JsonObject report) {
        Map<String, List<String>> result = new HashMap<>();
        for (Map.Entry<String, JsonElement> registry : report.entrySet()) {
            JsonObject body = registry.getValue().getAsJsonObject();
            JsonObject entries = body.has("entries") ? body.getAsJsonObject("entries") : new JsonObject();
            result.put(normalize(registry.getKey()), List.copyOf(entries.keySet()));
        }
        return new RegistryData(result);
    }

    public static String normalize(String id) {
        return id.indexOf(':') >= 0 ? id : "minecraft:" + id;
    }
}
