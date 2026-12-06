package com.asdrucorp.intellip.misode;

import com.asdrucorp.intellip.project.DataPackScanner;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.stream.Stream;

/**
 * Mirrors the project's packs into a misode project, so misode's checker knows the project's own loot tables, tags,
 * functions, models and so on, and its worldgen previews can read the project's density functions and noise settings.
 *
 * <p>misode keeps a project's files in its IndexedDB, one entry per file below the project's root URI. The mirror is
 * one-way (the disk is the truth) and incremental: each file is stamped with its size and modification time, the
 * stamp is stored on misode's entry, and only files whose stamp differs are read and sent. Paths keep the project's
 * layout ({@code datapack/data/…}, {@code resourcepack/assets/…}); misode finds each pack by its {@code pack.mcmeta}.
 * Text files are copied; other files (textures, sounds, structures) become empty placeholders, enough for references
 * to them to resolve.
 */
public final class PackMirror {

    /** Text files bigger than this become placeholders. */
    static final long MAX_TEXT_BYTES = 1_000_000;
    /** A project with more pack files than this is only partly mirrored. */
    static final int MAX_FILES = 50_000;
    /** Roughly how many characters of file text go to the page at once. */
    static final int BATCH_CHARS = 1_000_000;
    /** The stamp of a placeholder, whose (empty) content never changes. */
    static final String PLACEHOLDER = "placeholder";

    private static final Set<String> TEXT_EXTENSIONS = Set.of(
            "json", "jsonc", "mcmeta", "mcfunction", "txt", "lang", "properties", "fsh", "vsh", "glsl");
    private static final String PROJECTS_URI = "file:///root/projects/";

    /** Plans a mirror; {@link PackMirror#planner} runs {@link #plan} off the caller's thread, a lambda in tests. */
    @FunctionalInterface
    public interface Planner {
        CompletableFuture<Plan> plan(Path root, Map<String, String> mirrored, String version);
    }

    /**
     * The misode project that mirrors a folder.
     *
     * @param name      shown in misode's project list: the folder's name (misode makes it unique)
     * @param rootUri   where its files live in misode's IndexedDB, stable per folder
     * @param namespace the first namespace of the data packs other than {@code minecraft}, or null
     * @param version   the misode version id new projects get, or null for misode's default
     */
    public record Project(String name, String rootUri, String namespace, String version) {
    }

    /** One file to write: {@code path} relative to the project root, {@code text} empty for placeholders. */
    public record Write(String path, String stamp, String text) {
    }

    /** What goes to the page in one call. */
    public record Batch(List<Write> writes, List<String> deletes) {
        public Batch {
            writes = List.copyOf(writes);
            deletes = List.copyOf(deletes);
        }
    }

    /**
     * What to change in misode.
     *
     * @param project    the misode project to register and open, or null when the folder has no packs
     * @param batches    the writes and deletes, deletes in the first; empty when misode is up to date
     * @param structural whether files are added or removed: misode only sees those after a reload, while changed
     *                   contents are read where they are used
     * @param stamps     the stamps misode holds once the batches are applied
     */
    public record Plan(Project project, List<Batch> batches, boolean structural, Map<String, String> stamps) {
        public Plan {
            batches = List.copyOf(batches);
            stamps = Map.copyOf(stamps);
        }

        public boolean isEmpty() {
            return batches.isEmpty();
        }
    }

    private PackMirror() {
    }

    /** A {@link Planner} that plans on {@code executor}. */
    public static Planner planner(Executor executor) {
        return (root, mirrored, version) -> CompletableFuture.supplyAsync(() -> {
            try {
                return plan(root, mirrored, version);
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }, executor);
    }

    /** The IndexedDB root of the misode project that mirrors {@code folder}. */
    public static String rootUri(Path folder) {
        String key = folder.toAbsolutePath().normalize().toString();
        if (key.contains("\\")) {
            // Windows paths are case-insensitive.
            key = key.toLowerCase(Locale.ROOT);
        }
        try {
            byte[] hash = MessageDigest.getInstance("SHA-1").digest(key.getBytes(StandardCharsets.UTF_8));
            return PROJECTS_URI + "intellip-" + HexFormat.of().formatHex(hash, 0, 6) + "/";
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /**
     * Compares the packs in {@code root} with what misode holds ({@code mirrored}: path → stamp, a null stamp for an
     * entry misode wrote itself) and reads the files that differ.
     */
    public static Plan plan(Path root, Map<String, String> mirrored, String version) throws IOException {
        Path folder = root.toAbsolutePath().normalize();
        Map<String, String> stamps = snapshot(folder);
        Project project = new Project(name(folder), rootUri(folder), namespace(folder), version);

        List<String> deletes = new ArrayList<>();
        for (String path : new TreeMap<>(mirrored).keySet()) {
            if (!stamps.containsKey(path)) {
                deletes.add(path);
            }
        }
        boolean structural = !deletes.isEmpty();
        Map<String, String> result = new TreeMap<>(stamps);
        List<Batch> batches = new ArrayList<>();
        List<Write> writes = new ArrayList<>();
        int chars = 0;
        for (Map.Entry<String, String> file : stamps.entrySet()) {
            String path = file.getKey();
            String stamp = file.getValue();
            if (stamp.equals(mirrored.get(path))) {
                continue;
            }
            String text = "";
            if (!stamp.equals(PLACEHOLDER)) {
                try {
                    text = Files.readString(folder.resolve(path), StandardCharsets.UTF_8);
                } catch (IOException | RuntimeException e) {
                    // Deleted since the walk, or not UTF-8: leave misode's copy as it is.
                    result.remove(path);
                    if (mirrored.containsKey(path)) {
                        result.put(path, mirrored.get(path));
                    }
                    continue;
                }
            }
            structural |= !mirrored.containsKey(path);
            writes.add(new Write(path, stamp, text));
            chars += text.length() + path.length();
            if (chars >= BATCH_CHARS) {
                batches.add(new Batch(writes, batches.isEmpty() ? deletes : List.of()));
                writes = new ArrayList<>();
                chars = 0;
            }
        }
        if (!writes.isEmpty() || (batches.isEmpty() && !deletes.isEmpty())) {
            batches.add(new Batch(writes, batches.isEmpty() ? deletes : List.of()));
        }
        result.values().removeIf(Objects::isNull);
        return new Plan(stamps.isEmpty() ? null : project, batches, structural, result);
    }

    /**
     * Every file of the packs in {@code folder}, relative to it with {@code /} separators, with its stamp: each pack's
     * {@code pack.mcmeta}, {@code pack.png} and everything below its {@code data/} and {@code assets/} folders.
     * Symbolic links and junctions are not followed.
     */
    static Map<String, String> snapshot(Path folder) throws IOException {
        Set<Path> packs = new LinkedHashSet<>(DataPackScanner.dataPacks(folder));
        packs.addAll(DataPackScanner.resourcePacks(folder));
        Map<String, String> stamps = new TreeMap<>();
        for (Path pack : packs) {
            for (String name : List.of("pack.mcmeta", "pack.png")) {
                Path file = pack.resolve(name);
                if (Files.isRegularFile(file)) {
                    add(folder, file, Files.readAttributes(file, BasicFileAttributes.class), stamps);
                }
            }
            for (String content : List.of("data", "assets")) {
                Path dir = pack.resolve(content);
                if (Files.isDirectory(dir)) {
                    walk(folder, dir, stamps);
                }
            }
        }
        return stamps;
    }

    private static void walk(Path folder, Path start, Map<String, String> stamps) throws IOException {
        Files.walkFileTree(start, new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) {
                boolean link = attrs.isOther() || attrs.isSymbolicLink();
                return link && !dir.equals(start) ? FileVisitResult.SKIP_SUBTREE : FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
                if (attrs.isRegularFile()) {
                    add(folder, file, attrs, stamps);
                }
                return stamps.size() >= MAX_FILES ? FileVisitResult.TERMINATE : FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFileFailed(Path file, IOException e) {
                return FileVisitResult.CONTINUE;
            }
        });
    }

    private static void add(Path folder, Path file, BasicFileAttributes attrs, Map<String, String> stamps) {
        String path = folder.relativize(file).toString().replace('\\', '/');
        boolean text = TEXT_EXTENSIONS.contains(extension(path)) && attrs.size() <= MAX_TEXT_BYTES;
        stamps.put(path, text ? attrs.size() + ":" + attrs.lastModifiedTime().toMillis() : PLACEHOLDER);
    }

    private static String extension(String path) {
        int slash = path.lastIndexOf('/');
        int dot = path.lastIndexOf('.');
        return dot > slash ? path.substring(dot + 1).toLowerCase(Locale.ROOT) : "";
    }

    private static String name(Path folder) {
        Path name = folder.getFileName();
        return name == null ? folder.toString() : name.toString();
    }

    /** The first namespace (alphabetically) of the data packs other than {@code minecraft}, or null. */
    static String namespace(Path folder) throws IOException {
        for (Path pack : DataPackScanner.dataPacks(folder)) {
            try (Stream<Path> children = Files.list(pack.resolve("data"))) {
                String found = children.filter(Files::isDirectory)
                        .map(child -> child.getFileName().toString())
                        .filter(name -> !name.equals("minecraft") && name.matches("[a-z0-9_.-]+"))
                        .sorted()
                        .findFirst()
                        .orElse(null);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }
}
