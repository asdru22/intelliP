package com.asdrucorp.intellip.settings;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * Keeps the {@link UserSettings} in a small JSON file ({@code {"theme": "darcula", "treeIndent": 18, "wordWrap": false,
 * "keymap": {"SAVE": ["ctrl S", "ctrl shift S"], "EXIT": []}, "imageEditor": {"paletteWidth": 0, "sideWidth": 300}}};
 * the keymap holds only the actions the user changed).
 * Values missing from the file, or of the wrong type, take the defaults given to {@link #load} (the {@code intellip.ui.*}
 * configuration). Failing to read or write the file is never an error: the defaults are then used, or the change is not
 * kept.
 */
public final class SettingsStore {

    private static final Logger log = LoggerFactory.getLogger(SettingsStore.class);
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    private final Path file;

    /** @param file the JSON file, e.g. {@code ~/.intellip/settings.json}; created on the first {@link #save} */
    public SettingsStore(Path file) {
        this.file = file;
    }

    /** The stored settings, each missing value taken from {@code defaults}. */
    public synchronized UserSettings load(UserSettings defaults) {
        JsonObject json = read();
        return new UserSettings(
                string(json, "theme", defaults.theme()),
                integer(json, "treeIndent", defaults.treeIndent()),
                bool(json, "wordWrap", defaults.wordWrap()),
                keymap(json.get("keymap")),
                sidebars(json.get("imageEditor"), defaults.sidebars()));
    }

    public synchronized void save(UserSettings settings) {
        JsonObject json = read();
        json.addProperty("theme", settings.theme());
        json.addProperty("treeIndent", settings.treeIndent());
        json.addProperty("wordWrap", settings.wordWrap());
        JsonObject keymap = new JsonObject();
        settings.keymap().overrides().forEach((action, shortcuts) -> {
            JsonArray keys = new JsonArray();
            shortcuts.forEach(shortcut -> keys.add(shortcut.toString()));
            keymap.add(action.name(), keys);
        });
        json.add("keymap", keymap);
        JsonObject imageEditor = new JsonObject();
        imageEditor.addProperty("paletteWidth", settings.sidebars().palette());
        imageEditor.addProperty("sideWidth", settings.sidebars().side());
        json.add("imageEditor", imageEditor);
        try {
            Files.createDirectories(file.toAbsolutePath().getParent());
            Files.writeString(file, GSON.toJson(json), StandardCharsets.UTF_8);
        } catch (IOException e) {
            log.warn("Cannot save the settings to {}", file, e);
        }
    }

    /** The file's object, keeping keys this version does not know; empty when missing or unreadable. */
    private JsonObject read() {
        if (!Files.isRegularFile(file)) {
            return new JsonObject();
        }
        try {
            JsonElement json = JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8));
            return json.isJsonObject() ? json.getAsJsonObject() : new JsonObject();
        } catch (IOException | RuntimeException e) {
            log.warn("Cannot read the settings from {}", file, e);
            return new JsonObject();
        }
    }

    /** The stored keymap changes; unknown actions and unreadable shortcuts are skipped. */
    private static Keymap keymap(JsonElement element) {
        if (element == null || !element.isJsonObject()) {
            return Keymap.DEFAULT;
        }
        Map<KeyAction, List<Shortcut>> overrides = new EnumMap<>(KeyAction.class);
        for (Map.Entry<String, JsonElement> entry : element.getAsJsonObject().entrySet()) {
            if (KeyAction.byId(entry.getKey()).orElse(null) instanceof KeyAction action && entry.getValue().isJsonArray()) {
                List<Shortcut> shortcuts = new ArrayList<>();
                for (JsonElement key : entry.getValue().getAsJsonArray()) {
                    if (key.isJsonPrimitive() && key.getAsJsonPrimitive().isString()) {
                        Shortcut.parse(key.getAsString()).filter(s -> !shortcuts.contains(s)).ifPresent(shortcuts::add);
                    }
                }
                overrides.put(action, shortcuts);
            }
        }
        return Keymap.of(overrides);
    }

    private static SidebarWidths sidebars(JsonElement element, SidebarWidths fallback) {
        if (element == null || !element.isJsonObject()) {
            return fallback;
        }
        JsonObject json = element.getAsJsonObject();
        return new SidebarWidths(integer(json, "paletteWidth", fallback.palette()),
                integer(json, "sideWidth", fallback.side()));
    }

    private static String string(JsonObject json, String key, String fallback) {
        return primitive(json, key) instanceof JsonPrimitive value && value.isString() ? value.getAsString() : fallback;
    }

    private static int integer(JsonObject json, String key, int fallback) {
        return primitive(json, key) instanceof JsonPrimitive value && value.isNumber() ? value.getAsInt() : fallback;
    }

    private static boolean bool(JsonObject json, String key, boolean fallback) {
        return primitive(json, key) instanceof JsonPrimitive value && value.isBoolean() ? value.getAsBoolean() : fallback;
    }

    private static JsonPrimitive primitive(JsonObject json, String key) {
        JsonElement element = json.get(key);
        return element != null && element.isJsonPrimitive() ? element.getAsJsonPrimitive() : null;
    }
}
