package com.asdrucorp.intellip.store;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;

/**
 * A small JSON file the IDE keeps its own state in (settings, recent folders, update state, project settings).
 * Reading never fails: a missing file reads as nothing, an unreadable one is logged and reads as nothing. Writing is
 * {@linkplain AtomicFiles atomic}, pretty printed and ends with a line break, so a crash mid-write leaves the old file
 * whole.
 */
public final class JsonFile {

    private static final Logger log = LoggerFactory.getLogger(JsonFile.class);

    private final Path file;
    private final String description;

    /**
     * @param file        the file, created with its folders on the first {@link #write}
     * @param description what the file holds, for log messages ("the settings")
     */
    public JsonFile(Path file, String description) {
        this.file = file;
        this.description = description;
    }

    public Path path() {
        return file;
    }

    /** The file's JSON; empty when the file is missing or cannot be read or parsed. */
    public Optional<JsonElement> read() {
        if (!Files.isRegularFile(file)) {
            return Optional.empty();
        }
        try {
            return Optional.of(JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8)));
        } catch (IOException | RuntimeException e) {
            log.warn("Cannot read {} from {}", description, file, e);
            return Optional.empty();
        }
    }

    /**
     * The file's object, keeping keys this version does not know, so a store can change its own keys and write it
     * back; a new empty object when the file is missing, unreadable or not an object.
     */
    public JsonObject readObject() {
        return read().filter(JsonElement::isJsonObject).map(JsonElement::getAsJsonObject).orElseGet(JsonObject::new);
    }

    /** Replaces the file with {@code json}. */
    public void write(JsonElement json) throws IOException {
        AtomicFiles.writeString(file, Json.PRETTY.toJson(json) + "\n");
    }

    /** {@link #write}, logging a failure instead of throwing: for state that is simply not kept when it cannot be. */
    public void writeOrWarn(JsonElement json) {
        try {
            write(json);
        } catch (IOException e) {
            log.warn("Cannot save {} to {}", description, file, e);
        }
    }
}
