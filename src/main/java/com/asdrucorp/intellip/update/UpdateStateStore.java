package com.asdrucorp.intellip.update;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.format.DateTimeParseException;

/**
 * Keeps the {@link UpdateState} in a small JSON file ({@code {"checkOnStartup": true, "skipped": "0.1.7",
 * "lastCheck": "2026-12-06T10:00:00Z"}}). Missing or unreadable values take the defaults; failing to read or write
 * is never an error.
 */
public final class UpdateStateStore {

    private static final Logger log = LoggerFactory.getLogger(UpdateStateStore.class);
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    private final Path file;

    public UpdateStateStore(Path file) {
        this.file = file;
    }

    public synchronized UpdateState load() {
        if (!Files.isRegularFile(file)) {
            return UpdateState.DEFAULT;
        }
        try {
            JsonElement element = JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8));
            if (!element.isJsonObject()) {
                return UpdateState.DEFAULT;
            }
            JsonObject json = element.getAsJsonObject();
            JsonElement value = json.get("checkOnStartup");
            boolean check = value == null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isBoolean()
                    || value.getAsBoolean();
            return new UpdateState(check, string(json, "skipped"), instant(string(json, "lastCheck")));
        } catch (IOException | RuntimeException e) {
            log.warn("Cannot read the update state from {}", file, e);
            return UpdateState.DEFAULT;
        }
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
        try {
            Files.createDirectories(file.toAbsolutePath().getParent());
            Files.writeString(file, GSON.toJson(json), StandardCharsets.UTF_8);
        } catch (IOException e) {
            log.warn("Cannot save the update state to {}", file, e);
        }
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
