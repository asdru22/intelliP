package com.asdrucorp.intellip.project;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Reads and writes {@link ProjectSettings} as {@code <project>/.intellip/project.json}
 * ({@code {"minecraftVersion": "26.3", "testWorld": "C:\…\saves\Test"}}). Keys this version does not know are
 * kept. A missing or unreadable file is a project without settings.
 */
public final class ProjectSettingsStore {

    private static final Logger log = LoggerFactory.getLogger(ProjectSettingsStore.class);
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final String ITEM_MODIFIERS = "itemModifiers";
    private static final String STRUCTURE_COPIES = "structureCopies";

    private ProjectSettingsStore() {
    }

    public static Path file(Path root) {
        return root.resolve(".intellip").resolve("project.json");
    }

    public static ProjectSettings load(Path root) {
        JsonObject json = read(file(root));
        Path world = null;
        if (string(json, "testWorld") instanceof String text && !text.isBlank()) {
            try {
                world = Path.of(text);
            } catch (InvalidPathException e) {
                log.warn("Ignoring the test world {} of {}", text, root);
            }
        }
        return new ProjectSettings(string(json, "minecraftVersion"), world);
    }

    public static void save(Path root, ProjectSettings settings) throws IOException {
        Path file = file(root);
        JsonObject json = read(file);
        if (settings.minecraftVersion() == null) {
            json.remove("minecraftVersion");
        } else {
            json.addProperty("minecraftVersion", settings.minecraftVersion());
        }
        if (settings.testWorld() == null) {
            json.remove("testWorld");
        } else {
            json.addProperty("testWorld", settings.testWorld().toAbsolutePath().normalize().toString());
        }
        Files.createDirectories(file.getParent());
        Files.writeString(file, GSON.toJson(json) + "\n", StandardCharsets.UTF_8);
    }

    /**
     * The loot functions Tools → New Item… applies by default, as written in the loot table's {@code functions}
     * ({@code "itemModifiers": ["brt:item/add_tooltip_lore", {"function": "minecraft:reference", …}]}), empty when none
     * were saved.
     */
    public static List<JsonElement> itemModifiers(Path root) {
        JsonElement value = read(file(root)).get(ITEM_MODIFIERS);
        List<JsonElement> functions = new ArrayList<>();
        if (value != null && value.isJsonArray()) {
            for (JsonElement function : value.getAsJsonArray()) {
                if (function.isJsonObject() || function.isJsonPrimitive() && function.getAsJsonPrimitive().isString()) {
                    functions.add(function);
                }
            }
        }
        return functions;
    }

    /** Saves the default loot functions of New Item…, keeping every other setting. */
    public static void saveItemModifiers(Path root, List<JsonElement> functions) throws IOException {
        Path file = file(root);
        JsonObject json = read(file);
        if (functions.isEmpty()) {
            json.remove(ITEM_MODIFIERS);
        } else {
            JsonArray array = new JsonArray();
            functions.forEach(function -> array.add(function.deepCopy()));
            json.add(ITEM_MODIFIERS, array);
        }
        Files.createDirectories(file.getParent());
        Files.writeString(file, GSON.toJson(json) + "\n", StandardCharsets.UTF_8);
    }

    /**
     * The rules Tools → Copy Structures from World… copies with ({@code "structureCopies": [{"sourceNamespace": "",
     * "sourceFolder": "rooms", "pack": "datapack", "namespace": "brt", "folder": "dungeon/rooms"}]}), empty when none
     * were saved.
     */
    public static List<WorldStructures.Rule> structureRules(Path root) {
        JsonElement value = read(file(root)).get(STRUCTURE_COPIES);
        List<WorldStructures.Rule> rules = new ArrayList<>();
        if (value != null && value.isJsonArray()) {
            for (JsonElement element : value.getAsJsonArray()) {
                if (element.isJsonObject()) {
                    JsonObject rule = element.getAsJsonObject();
                    rules.add(new WorldStructures.Rule(string(rule, "sourceNamespace"), string(rule, "sourceFolder"),
                            string(rule, "pack"), string(rule, "namespace"), string(rule, "folder")));
                }
            }
        }
        return rules;
    }

    /** Saves the rules of Copy Structures from World…, keeping every other setting. */
    public static void saveStructureRules(Path root, List<WorldStructures.Rule> rules) throws IOException {
        Path file = file(root);
        JsonObject json = read(file);
        if (rules.isEmpty()) {
            json.remove(STRUCTURE_COPIES);
        } else {
            JsonArray array = new JsonArray();
            for (WorldStructures.Rule rule : rules) {
                JsonObject object = new JsonObject();
                object.addProperty("sourceNamespace", rule.sourceNamespace());
                object.addProperty("sourceFolder", rule.sourceFolder());
                object.addProperty("pack", rule.pack());
                object.addProperty("namespace", rule.namespace());
                object.addProperty("folder", rule.folder());
                array.add(object);
            }
            json.add(STRUCTURE_COPIES, array);
        }
        Files.createDirectories(file.getParent());
        Files.writeString(file, GSON.toJson(json) + "\n", StandardCharsets.UTF_8);
    }

    private static JsonObject read(Path file) {
        if (!Files.isRegularFile(file)) {
            return new JsonObject();
        }
        try {
            JsonElement json = JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8));
            return json.isJsonObject() ? json.getAsJsonObject() : new JsonObject();
        } catch (IOException | RuntimeException e) {
            log.warn("Cannot read the project settings {}", file, e);
            return new JsonObject();
        }
    }

    private static String string(JsonObject json, String key) {
        JsonElement value = json.get(key);
        return value != null && value.isJsonPrimitive() && value.getAsJsonPrimitive().isString() ? value.getAsString() : null;
    }
}
