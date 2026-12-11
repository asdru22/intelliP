package com.asdrucorp.intellip.settings;

import com.asdrucorp.intellip.store.JsonFile;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;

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

    private final JsonFile file;

    /** @param file the JSON file, e.g. {@code ~/.intellip/settings.json}; created on the first {@link #save} */
    public SettingsStore(Path file) {
        this.file = new JsonFile(file, "the settings");
    }

    /** The stored settings, each missing value taken from {@code defaults}. */
    public synchronized UserSettings load(UserSettings defaults) {
        JsonObject json = file.readObject();
        return new UserSettings(
                string(json, "theme", defaults.theme()),
                integer(json, "treeIndent", defaults.treeIndent()),
                bool(json, "wordWrap", defaults.wordWrap()),
                keymap(json.get("keymap")),
                sidebars(json.get("imageEditor"), defaults.sidebars()),
                bool(json, "misodeMirror", defaults.misodeMirror()));
    }

    public synchronized void save(UserSettings settings) {
        JsonObject json = file.readObject();
        json.addProperty("theme", settings.theme());
        json.addProperty("treeIndent", settings.treeIndent());
        json.addProperty("wordWrap", settings.wordWrap());
        json.addProperty("misodeMirror", settings.misodeMirror());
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
        file.writeOrWarn(json);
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
