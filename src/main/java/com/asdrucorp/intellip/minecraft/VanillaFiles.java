package com.asdrucorp.intellip.minecraft;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * The vanilla packs of one Minecraft version, to browse: the server jar's {@code data/} and the client jar's
 * {@code assets/}, as one read-only tree of paths ({@code data/minecraft/recipe/stick.json}). Only names are held (the
 * listings {@code vanilla-data.txt} and {@code vanilla-assets.txt} already cached), about 20,000 of them, indexed by
 * folder so a tree can load one folder at a time. A file is read out of its jar only when it is opened
 * ({@link #extract}), into {@code <version dir>/vanilla/}, where its path keeps the pack layout, so the editor knows
 * which kind of file it is. Immutable.
 */
public final class VanillaFiles {

    /** One child of a folder. */
    public record Entry(String name, String path, boolean folder) {
    }

    /** No version loaded, or one without its jars: an empty tree. */
    public static final VanillaFiles NONE = new VanillaFiles(null, null, List.of());

    /** The folder below the version's cache folder that opened files are read into. */
    static final String EXTRACTED = "vanilla";

    private final Path versionDir;
    private final String version;
    private final int files;
    /** Children by folder path ({@code ""} for the top, {@code "data/minecraft"} …): folders first, then by name. */
    private final Map<String, List<Entry>> children;
    /** Every file path, sorted. */
    private final List<String> paths;

    private VanillaFiles(Path versionDir, String version, Collection<String> paths) {
        this.versionDir = versionDir;
        this.version = version;
        this.paths = paths.stream().sorted().distinct().toList();
        this.files = this.paths.size();
        this.children = index(this.paths);
    }

    /**
     * The vanilla files of the version cached in {@code versionDir}, from the listings of its jars; a listing that
     * cannot be read leaves its half of the tree out.
     */
    static VanillaFiles of(Path versionDir, String version) {
        List<String> all = new ArrayList<>();
        try {
            VanillaDataPack.files(versionDir).forEach(path -> all.add("data/" + path));
        } catch (IOException | RuntimeException e) {
            // no server jar: no data/
        }
        try {
            VanillaDataPack.assetFiles(versionDir).forEach(path -> all.add("assets/" + path));
        } catch (IOException | RuntimeException e) {
            // no client jar: no assets/
        }
        return new VanillaFiles(versionDir, version, all);
    }

    /** For tests: the given paths, read from the jars in {@code versionDir} when extracted. */
    public static VanillaFiles of(Path versionDir, String version, Collection<String> paths) {
        return new VanillaFiles(versionDir, version, paths);
    }

    /** The Minecraft version id, or null for {@link #NONE}. */
    public String version() {
        return version;
    }

    public boolean isEmpty() {
        return files == 0;
    }

    /** How many files there are. */
    public int size() {
        return files;
    }

    /** The children of {@code folder} ({@code ""} for the top: {@code data} and {@code assets}); empty when unknown. */
    public List<Entry> children(String folder) {
        return children.getOrDefault(folder, List.of());
    }

    /**
     * The files whose path holds every word of {@code query} (case ignored), best first: name equal to the query, name
     * starting with it, name holding it, then the rest; shorter paths first. At most {@code limit}.
     */
    public List<Entry> search(String query, int limit) {
        String lower = query.strip().toLowerCase(Locale.ROOT);
        if (lower.isEmpty()) {
            return List.of();
        }
        String[] words = lower.split("\\s+");
        record Hit(String path, int rank) {
        }
        List<Hit> hits = new ArrayList<>();
        for (String path : paths) {
            String lowerPath = path.toLowerCase(Locale.ROOT);
            boolean all = true;
            for (String word : words) {
                if (!lowerPath.contains(word)) {
                    all = false;
                    break;
                }
            }
            if (!all) {
                continue;
            }
            String name = lowerPath.substring(lowerPath.lastIndexOf('/') + 1);
            String stem = name.contains(".") ? name.substring(0, name.lastIndexOf('.')) : name;
            int rank = stem.equals(lower) || name.equals(lower) ? 0 : name.startsWith(lower) ? 1 : name.contains(lower) ? 2 : 3;
            hits.add(new Hit(path, rank));
        }
        return hits.stream()
                .sorted(Comparator.comparingInt(Hit::rank).thenComparingInt(hit -> hit.path().length())
                        .thenComparing(Hit::path))
                .limit(limit)
                .map(hit -> new Entry(hit.path().substring(hit.path().lastIndexOf('/') + 1), hit.path(), false))
                .toList();
    }

    /** The version's client jar (its {@code assets/}: block models and textures), when it is cached. */
    public Optional<Path> clientJar() {
        Path jar = versionDir == null ? null : versionDir.resolve(VanillaDataPack.CLIENT_JAR);
        return jar != null && Files.isRegularFile(jar) ? Optional.of(jar) : Optional.empty();
    }

    /** Whether {@code path} is one of the files. */
    public boolean contains(String path) {
        int slash = path.lastIndexOf('/');
        String folder = slash < 0 ? "" : path.substring(0, slash);
        return children(folder).stream().anyMatch(entry -> !entry.folder() && entry.path().equals(path));
    }

    /**
     * The file {@code path} on disk, read out of its jar the first time: {@code <version dir>/vanilla/<path>}. Nothing
     * there is ever written back; the editor opens these files read-only. Reads a jar: call it off the UI thread.
     *
     * @throws IOException if {@code path} is none of the files or its jar cannot be read
     */
    public Path extract(String path) throws IOException {
        if (versionDir == null || !contains(path)) {
            throw new IOException("Not a vanilla file: " + path);
        }
        Path root = versionDir.resolve(EXTRACTED);
        Path target = root.resolve(path).normalize();
        if (!target.startsWith(root)) {
            throw new IOException("Not a vanilla file: " + path);
        }
        if (Files.isRegularFile(target)) {
            return target;
        }
        byte[] bytes = VanillaDataPack.entry(versionDir, path);
        Files.createDirectories(target.getParent());
        Path temporary = Files.createTempFile(target.getParent(), ".extract", ".tmp");
        try {
            Files.write(temporary, bytes);
            Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } finally {
            Files.deleteIfExists(temporary);
        }
        return target;
    }

    private static Map<String, List<Entry>> index(List<String> paths) {
        Map<String, Set<String>> folders = new HashMap<>();
        Map<String, List<String>> files = new HashMap<>();
        for (String path : paths) {
            int slash = path.lastIndexOf('/');
            String folder = slash < 0 ? "" : path.substring(0, slash);
            files.computeIfAbsent(folder, _ -> new ArrayList<>()).add(path);
            // register every folder above it in its parent
            String child = folder;
            while (!child.isEmpty()) {
                int up = child.lastIndexOf('/');
                String parent = up < 0 ? "" : child.substring(0, up);
                if (!folders.computeIfAbsent(parent, _ -> new LinkedHashSet<>()).add(child)) {
                    break;
                }
                child = parent;
            }
        }
        Map<String, List<Entry>> children = new HashMap<>();
        Set<String> all = new HashSet<>(folders.keySet());
        all.addAll(files.keySet());
        for (String folder : all) {
            List<Entry> entries = new ArrayList<>();
            folders.getOrDefault(folder, Set.of()).stream().sorted(VanillaFiles::byName)
                    .forEach(sub -> entries.add(new Entry(nameOf(sub), sub, true)));
            files.getOrDefault(folder, List.of()).stream().sorted(VanillaFiles::byName)
                    .forEach(file -> entries.add(new Entry(nameOf(file), file, false)));
            children.put(folder, List.copyOf(entries));
        }
        return Map.copyOf(children);
    }

    private static int byName(String a, String b) {
        return String.CASE_INSENSITIVE_ORDER.compare(nameOf(a), nameOf(b));
    }

    private static String nameOf(String path) {
        return path.substring(path.lastIndexOf('/') + 1);
    }
}
