package com.asdrucorp.intellip.minecraft;

import com.asdrucorp.intellip.language.sounds.SoundEvent;
import com.asdrucorp.intellip.language.sounds.SoundsDocument;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.stream.Stream;

/**
 * The game's own sounds, as the Minecraft launcher installed them: neither jar holds them, the launcher downloads them
 * into {@code <game dir>/assets/objects/} by the version's asset index ({@code assets/indexes/<id>.json}, file name →
 * SHA-1). Read from disk only, never downloaded: without an installed game there are none.
 *
 * <p>Gives every sound file ({@code minecraft:mob/zombie/say1}, playable from its object file) and the vanilla
 * {@code sounds.json} (every sound event with its subtitle and sounds).
 */
public final class LauncherSounds {

    private static final Logger log = LoggerFactory.getLogger(LauncherSounds.class);

    public static final LauncherSounds EMPTY = new LauncherSounds(null, null, Map.of(), List.of());

    private final String indexId;
    private final Path objects;
    /** {@code minecraft:mob/zombie/say1} → SHA-1 of the object, sorted by name. */
    private final Map<String, String> files;
    private final List<SoundEvent> events;

    private LauncherSounds(String indexId, Path objects, Map<String, String> files, List<SoundEvent> events) {
        this.indexId = indexId;
        this.objects = objects;
        this.files = files;
        this.events = events;
    }

    /**
     * Reads the sounds of {@code version} installed in {@code gameDirectory}: the asset index its launcher version file
     * names, else the newest index there is. {@link #EMPTY} when the game is not installed or nothing can be read.
     */
    public static LauncherSounds load(Path gameDirectory, String version) {
        if (gameDirectory == null) {
            return EMPTY;
        }
        Path indexes = gameDirectory.resolve("assets").resolve("indexes");
        Optional<Path> index = indexOf(gameDirectory, version).map(id -> indexes.resolve(id + ".json"))
                .filter(Files::isRegularFile).or(() -> newestIndex(indexes));
        if (index.isEmpty()) {
            return EMPTY;
        }
        try {
            return read(index.get(), gameDirectory.resolve("assets").resolve("objects"));
        } catch (IOException | RuntimeException e) {
            log.warn("Cannot read the asset index {}", index.get(), e);
            return EMPTY;
        }
    }

    static LauncherSounds read(Path index, Path objects) throws IOException {
        JsonObject json;
        try (Reader reader = Files.newBufferedReader(index, StandardCharsets.UTF_8)) {
            json = JsonParser.parseReader(reader).getAsJsonObject();
        }
        JsonObject entries = json.has("objects") ? json.getAsJsonObject("objects") : new JsonObject();
        Map<String, String> files = new TreeMap<>();
        String definitions = null;
        for (Map.Entry<String, JsonElement> entry : entries.entrySet()) {
            String name = entry.getKey();
            String hash = entry.getValue().getAsJsonObject().get("hash").getAsString();
            int sounds = name.indexOf("/sounds/");
            if (sounds > 0 && name.endsWith(".ogg") && name.indexOf('/') == sounds) {
                files.put(name.substring(0, sounds) + ":" + name.substring(sounds + 8, name.length() - 4), hash);
            } else if (name.equals("minecraft/sounds.json")) {
                definitions = hash;
            }
        }
        List<SoundEvent> events = List.of();
        if (definitions != null) {
            Path file = object(objects, definitions);
            if (Files.isRegularFile(file)) {
                events = SoundsDocument.parse(Files.readString(file, StandardCharsets.UTF_8)).events();
            }
        }
        String id = index.getFileName().toString().replaceFirst("\\.json$", "");
        return new LauncherSounds(id, objects, Collections.unmodifiableMap(files), events);
    }

    /** The asset index id the launcher's {@code versions/<version>/<version>.json} names. */
    private static Optional<String> indexOf(Path gameDirectory, String version) {
        if (version == null) {
            return Optional.empty();
        }
        Path file = gameDirectory.resolve("versions").resolve(version).resolve(version + ".json");
        if (!Files.isRegularFile(file)) {
            return Optional.empty();
        }
        try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            JsonObject json = JsonParser.parseReader(reader).getAsJsonObject();
            if (json.has("assetIndex")) {
                return Optional.of(json.getAsJsonObject("assetIndex").get("id").getAsString());
            }
            return json.has("assets") ? Optional.of(json.get("assets").getAsString()) : Optional.empty();
        } catch (IOException | RuntimeException e) {
            log.debug("Cannot read {}", file, e);
            return Optional.empty();
        }
    }

    private static Optional<Path> newestIndex(Path indexes) {
        if (!Files.isDirectory(indexes)) {
            return Optional.empty();
        }
        try (Stream<Path> files = Files.list(indexes)) {
            return files.filter(file -> file.getFileName().toString().endsWith(".json"))
                    .max(Comparator.comparing(LauncherSounds::modified));
        } catch (IOException e) {
            return Optional.empty();
        }
    }

    private static long modified(Path file) {
        try {
            return Files.getLastModifiedTime(file).toMillis();
        } catch (IOException e) {
            return 0;
        }
    }

    private static Path object(Path objects, String hash) {
        return objects.resolve(hash.substring(0, 2)).resolve(hash);
    }

    /** The asset index read, or null for {@link #EMPTY}. */
    public String indexId() {
        return indexId;
    }

    public boolean isEmpty() {
        return files.isEmpty() && events.isEmpty();
    }

    /** Every sound file, {@code minecraft:mob/zombie/say1}, sorted. */
    public List<String> files() {
        return new ArrayList<>(files.keySet());
    }

    /** The installed object file of the sound file {@code id}, if the launcher downloaded it. */
    public Optional<Path> file(String id) {
        String hash = files.get(id.contains(":") ? id : "minecraft:" + id);
        if (hash == null || objects == null) {
            return Optional.empty();
        }
        Path file = object(objects, hash);
        return Files.isRegularFile(file) ? Optional.of(file) : Optional.empty();
    }

    /** The vanilla sound events (names without namespace: all are {@code minecraft}'s), in file order. */
    public List<SoundEvent> events() {
        return events;
    }

    /** The vanilla definition of the event {@code id} ({@code minecraft:entity.zombie.ambient} or without namespace). */
    public Optional<SoundEvent> event(String id) {
        String name = id.startsWith("minecraft:") ? id.substring(10) : id;
        return events.stream().filter(event -> event.name().equals(name)).findFirst();
    }
}
