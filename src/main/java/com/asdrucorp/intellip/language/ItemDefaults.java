package com.asdrucorp.intellip.language;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import java.util.regex.Pattern;

/**
 * The components every vanilla item has by default, as the data generator writes them
 * ({@code reports/minecraft/components/item/<item>.json}: {@code {"components": {"minecraft:max_stack_size": 64, …}}}).
 * Read one item at a time, when first asked, and kept. Thread-safe; answers are copies.
 */
public final class ItemDefaults {

    /** No report: no item has known defaults. */
    public static final ItemDefaults EMPTY = new ItemDefaults(_ -> null);

    private static final Pattern NAME = Pattern.compile("[a-z0-9_.\\-]+");

    private final Function<String, JsonObject> reader;
    private final Map<String, Optional<JsonObject>> cache = new ConcurrentHashMap<>();

    private ItemDefaults(Function<String, JsonObject> reader) {
        this.reader = reader;
    }

    /** The defaults written in {@code reportDir} ({@code generated/reports/minecraft/components/item}). */
    public static ItemDefaults fromReports(Path reportDir) {
        return new ItemDefaults(name -> {
            Path file = reportDir.resolve(name + ".json");
            if (!Files.isRegularFile(file)) {
                return null;
            }
            try (Reader in = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
                JsonElement root = JsonParser.parseReader(in);
                return root.isJsonObject() && root.getAsJsonObject().get("components") instanceof JsonObject components
                        ? components : null;
            } catch (IOException | RuntimeException e) {
                return null;
            }
        });
    }

    /** For tests: the components of each item, by its path ({@code diamond_sword}). */
    public static ItemDefaults of(Map<String, JsonObject> components) {
        Map<String, JsonObject> copy = Map.copyOf(components);
        return new ItemDefaults(copy::get);
    }

    /**
     * The default components of the vanilla item {@code item} ({@code minecraft:diamond_sword} or
     * {@code diamond_sword}), keyed {@code minecraft:max_damage} …; empty for other namespaces and unknown items.
     */
    public Optional<JsonObject> components(String item) {
        String name = item.startsWith("minecraft:") ? item.substring("minecraft:".length()) : item;
        if (!NAME.matcher(name).matches()) {
            return Optional.empty();
        }
        return cache.computeIfAbsent(name, key -> Optional.ofNullable(reader.apply(key)))
                .map(JsonObject::deepCopy);
    }
}
