package com.asdrucorp.intellip.update;

import com.asdrucorp.intellip.store.JsonFile;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.nio.file.Path;
import java.time.Instant;
import java.time.format.DateTimeParseException;

/**
 * Keeps the {@link UpdateState} in a small JSON file ({@code {"checkOnStartup": true, "skipped": "0.1.7",
 * "lastCheck": "2026-12-06T10:00:00Z"}}). Missing or unreadable values take the defaults; failing to read or write
 * is never an error.
 */
public final class UpdateStateStore {

    private final JsonFile file;

    public UpdateStateStore(Path file) {
        this.file = new JsonFile(file, "the update state");
    }

    public synchronized UpdateState load() {
        JsonObject json = file.readObject();
        JsonElement value = json.get("checkOnStartup");
        boolean check = value == null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isBoolean()
                || value.getAsBoolean();
        return new UpdateState(check, string(json, "skipped"), instant(string(json, "lastCheck")));
    }

    public synchronized void save(UpdateState state) {
        JsonObject json = new JsonObject();
        json.addProperty("checkOnStartup", state.checkOnStartup());
        if (state.skipped() != null) {
            json.addProperty("skipped", state.skipped());
        }
        if (state.lastCheck() != null) {
            json.addProperty("lastCheck", state.lastCheck().toString());
        }
        file.writeOrWarn(json);
    }

    private static String string(JsonObject json, String key) {
        JsonElement value = json.get(key);
        return value != null && value.isJsonPrimitive() && value.getAsJsonPrimitive().isString() ? value.getAsString() : null;
    }

    private static Instant instant(String text) {
        if (text == null) {
            return null;
        }
        try {
            return Instant.parse(text);
        } catch (DateTimeParseException e) {
            return null;
        }
    }
}
