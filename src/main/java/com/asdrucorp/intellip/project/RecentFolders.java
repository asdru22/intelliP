package com.asdrucorp.intellip.project;

import com.google.gson.Gson;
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
import java.util.Optional;

/**
 * The folders opened in the IDE, most recent first, each with the files that were open in its editor tabs and the one
 * that was active, kept in a small JSON file
 * ({@code [{"folder": "C:\\...\\my_pack", "file": "C:\\...\\main.mcfunction", "open": ["C:\\...", ...]}, ...]}) so the IDE
 * can reopen the last folder and its tabs on startup. Entries written as plain strings (older versions) are folders
 * without a file; entries without {@code open} (older versions) had only their {@code file} open.
 * Failing to read or write the file is never an error: the list is then empty or not updated.
 */
public final class RecentFolders {

    static final int MAX = 10;
    private static final Logger log = LoggerFactory.getLogger(RecentFolders.class);
    private static final Gson GSON = new Gson();

    /** {@code file} is the active one of the {@code open} files, or null. */
    private record Entry(Path folder, Path file, List<Path> open) {
    }

    private final Path file;

    /** @param file the JSON file, e.g. {@code ~/.intellip/recent-folders.json}; created on the first {@link #opened} */
    public RecentFolders(Path file) {
        this.file = file;
    }

    /** The recent folders that still exist, most recent first. */
    public synchronized List<Path> list() {
        return read().stream().map(Entry::folder).filter(Files::isDirectory).toList();
    }

    /** Records that {@code folder} was opened: it moves to the front of the list and keeps its files. */
    public synchronized void opened(Path folder) {
        Path opened = normalize(folder);
        List<Entry> entries = read();
        Entry kept = entries.stream().filter(entry -> entry.folder().equals(opened)).findFirst()
                .orElse(new Entry(opened, null, List.of()));
        write(entries, kept);
    }

    /**
     * Records the files open in the editor's tabs, in tab order, and the {@code active} one (null for none) while
     * {@code folder} was the open folder; they become the folder's {@link #openFiles} and {@link #lastFile}. Files
     * outside the folder are left out.
     */
    public synchronized void filesOpened(Path folder, List<Path> open, Path active) {
        Path opened = normalize(folder);
        List<Path> inside = open.stream().map(RecentFolders::normalize).filter(path -> isInside(path, opened))
                .distinct().toList();
        Path target = active == null ? null : normalize(active);
        write(read(), new Entry(opened, target != null && inside.contains(target) ? target : null, inside));
    }

    private static boolean isInside(Path path, Path folder) {
        return path.startsWith(folder) && !path.equals(folder);
    }

    /** The file that was last open in {@code folder}, if it still exists inside it. */
    public synchronized Optional<Path> lastFile(Path folder) {
        Path wanted = normalize(folder);
        return read().stream()
                .filter(entry -> entry.folder().equals(wanted))
                .findFirst()
                .map(Entry::file)
                .filter(last -> isInside(last, wanted) && Files.isRegularFile(last));
    }

    /** The files that were open in {@code folder}'s editor tabs, in tab order, that still exist inside it. */
    public synchronized List<Path> openFiles(Path folder) {
        Path wanted = normalize(folder);
        return read().stream()
                .filter(entry -> entry.folder().equals(wanted))
                .findFirst()
                .map(Entry::open)
                .orElse(List.of())
                .stream()
                .filter(path -> isInside(path, wanted) && Files.isRegularFile(path))
                .toList();
    }

    private static Path normalize(Path path) {
        return path.toAbsolutePath().normalize();
    }

    /** Writes {@code first} followed by the other entries of {@code entries}. */
    private void write(List<Entry> entries, Entry first) {
        List<Entry> ordered = new ArrayList<>();
        ordered.add(first);
        entries.stream().filter(entry -> !entry.folder().equals(first.folder())).forEach(ordered::add);
        JsonArray json = new JsonArray();
        ordered.stream().limit(MAX).forEach(entry -> {
            JsonObject object = new JsonObject();
            object.addProperty("folder", entry.folder().toString());
            if (entry.file() != null) {
                object.addProperty("file", entry.file().toString());
            }
            JsonArray open = new JsonArray();
            entry.open().forEach(path -> open.add(path.toString()));
            object.add("open", open);
            json.add(object);
        });
        try {
            Files.createDirectories(file.getParent());
            Files.writeString(file, GSON.toJson(json), StandardCharsets.UTF_8);
        } catch (IOException e) {
            log.warn("Cannot save the recent folders to {}", file, e);
        }
    }

    private List<Entry> read() {
        if (!Files.isRegularFile(file)) {
            return List.of();
        }
        try {
            JsonElement json = JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8));
            List<Entry> entries = new ArrayList<>();
            if (json.isJsonArray()) {
                for (JsonElement element : json.getAsJsonArray()) {
                    entry(element).ifPresent(entries::add);
                }
            }
            return entries;
        } catch (IOException | RuntimeException e) {
            // RuntimeException covers malformed JSON and InvalidPathException.
            if (e instanceof InvalidPathException) {
                log.warn("Cannot read the recent folders from {}", file);
            } else {
                log.warn("Cannot read the recent folders from {}", file, e);
            }
            return List.of();
        }
    }

    private static Optional<Entry> entry(JsonElement element) {
        if (element.isJsonPrimitive()) {
            return Optional.of(new Entry(normalize(Path.of(element.getAsString())), null, List.of()));
        }
        if (!element.isJsonObject()) {
            return Optional.empty();
        }
        JsonObject object = element.getAsJsonObject();
        if (!object.has("folder") || !object.get("folder").isJsonPrimitive()) {
            return Optional.empty();
        }
        Path folder = normalize(Path.of(object.get("folder").getAsString()));
        Path last = object.has("file") && object.get("file").isJsonPrimitive()
                ? normalize(Path.of(object.get("file").getAsString()))
                : null;
        List<Path> open = new ArrayList<>();
        if (object.has("open") && object.get("open").isJsonArray()) {
            for (JsonElement path : object.getAsJsonArray("open")) {
                if (path.isJsonPrimitive()) {
                    open.add(normalize(Path.of(path.getAsString())));
                }
            }
        } else if (last != null) {
            open.add(last);
        }
        return Optional.of(new Entry(folder, last, List.copyOf(open)));
    }
}
