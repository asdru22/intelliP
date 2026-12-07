package com.asdrucorp.intellip.minecraft;

import com.google.gson.JsonParser;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipInputStream;

/**
 * Lists the vanilla data pack of one Minecraft version: the {@code data/} folder inside its server jar, which holds
 * the built-in advancements, loot tables, recipes, tags, worldgen files and so on. {@link #files} reads only names;
 * {@link #readJsonFiles} reads the JSON files' contents, to learn their shapes. Nothing is extracted.
 *
 * <p>Since 1.18 the server jar is a bundler and the game jar is nested in it ({@code META-INF/versions/<id>/server-<id>.jar});
 * running the data generator extracts it to {@code <work>/versions/}, which is read when present. The listing is
 * cached as {@code <version dir>/vanilla-data.txt}, one path relative to {@code data/} per line.
 */
final class VanillaDataPack {

    static final String CACHE_FILE = "vanilla-data.txt";
    private static final String DATA = "data/";
    /** Optional feature packs bundled with the game; not part of the default data. */
    private static final String FEATURE_PACKS = "data/minecraft/datapacks/";

    private VanillaDataPack() {
    }

    /**
     * Paths relative to {@code data/} of every vanilla data file of the version in {@code versionDir}
     * ({@code <cache>/<version>/}, holding {@code server.jar} and the data generator's {@code work/} folder).
     */
    static List<String> files(Path versionDir) throws IOException {
        Path cache = versionDir.resolve(CACHE_FILE);
        if (Files.isRegularFile(cache)) {
            return Files.readAllLines(cache, StandardCharsets.UTF_8).stream().filter(line -> !line.isBlank()).toList();
        }
        Optional<Path> extracted = extractedGameJar(versionDir.resolve("work").resolve("versions"));
        List<String> files;
        if (extracted.isPresent()) {
            try (ZipFile jar = new ZipFile(extracted.get().toFile())) {
                files = list(jar);
            }
        } else {
            Path serverJar = versionDir.resolve("server.jar");
            if (!Files.isRegularFile(serverJar)) {
                throw new IOException("No server jar in " + versionDir);
            }
            files = fromServerJar(serverJar);
        }
        Files.write(cache, files, StandardCharsets.UTF_8);
        return files;
    }

    /** Receives one vanilla JSON file. The stream is only valid during the call and must not be closed. */
    @FunctionalInterface
    interface JsonFileVisitor {
        void visit(String dataPath, InputStream content) throws IOException;
    }

    /**
     * Hands every JSON file of the vanilla data pack to {@code visitor}, with its path relative to {@code data/}.
     * Reads the game jar the data generator extracted, or the one nested in {@code server.jar}.
     */
    static void readJsonFiles(Path versionDir, JsonFileVisitor visitor) throws IOException {
        Optional<Path> extracted = extractedGameJar(versionDir.resolve("work").resolve("versions"));
        Path jarPath = extracted.orElse(versionDir.resolve("server.jar"));
        if (!Files.isRegularFile(jarPath)) {
            throw new IOException("No server jar in " + versionDir);
        }
        try (ZipFile jar = new ZipFile(jarPath.toFile())) {
            boolean direct = false;
            Enumeration<? extends ZipEntry> entries = jar.entries();
            while (entries.hasMoreElements()) {
                ZipEntry entry = entries.nextElement();
                String path = jsonPath(entry);
                if (path != null) {
                    direct = true;
                    try (InputStream in = jar.getInputStream(entry)) {
                        visitor.visit(path, in);
                    }
                }
            }
            if (direct) {
                return;
            }
            entries = jar.entries();
            while (entries.hasMoreElements()) {
                ZipEntry nested = entries.nextElement();
                if (nested.getName().startsWith("META-INF/versions/") && nested.getName().endsWith(".jar")) {
                    try (ZipInputStream in = new ZipInputStream(jar.getInputStream(nested))) {
                        ZipEntry entry;
                        while ((entry = in.getNextEntry()) != null) {
                            String path = jsonPath(entry);
                            if (path != null) {
                                visitor.visit(path, in);
                            }
                        }
                    }
                    return;
                }
            }
        }
        throw new IOException("The server jar in " + versionDir + " contains no data pack");
    }

    /**
     * The game's own classes ({@code net/minecraft/**}), by internal name, read from the game jar the data generator
     * extracted or the one nested in {@code server.jar}. Only bytes: nothing is loaded or run. Empty when there is no jar.
     */
    static Map<String, byte[]> gameClasses(Path versionDir) throws IOException {
        Map<String, byte[]> classes = serverClasses(versionDir);
        Path client = versionDir.resolve(CLIENT_JAR);
        if (Files.isRegularFile(client)) {
            // The client jar holds the common classes too, plus net/minecraft/client/**: item models, atlases …
            try (ZipFile jar = new ZipFile(client.toFile())) {
                Enumeration<? extends ZipEntry> entries = jar.entries();
                while (entries.hasMoreElements()) {
                    ZipEntry entry = entries.nextElement();
                    if (isGameClass(entry) && !classes.containsKey(className(entry))) {
                        try (InputStream in = jar.getInputStream(entry)) {
                            classes.put(className(entry), in.readAllBytes());
                        }
                    }
                }
            }
        }
        return classes;
    }

    static final String CLIENT_JAR = "client.jar";
    static final String ASSETS_CACHE_FILE = "vanilla-assets.txt";
    static final String LANG_CACHE_FILE = "vanilla-lang.txt";
    private static final String DEFAULT_LANG = "assets/minecraft/lang/en_us.json";
    private static final String ASSETS = "assets/";

    /**
     * Paths relative to {@code assets/} of every vanilla resource pack file in the version's {@code client.jar}
     * ({@code minecraft/textures/block/stone.png}), cached as {@code <version dir>/vanilla-assets.txt}. Empty without a
     * client jar.
     */
    static List<String> assetFiles(Path versionDir) throws IOException {
        Path cache = versionDir.resolve(ASSETS_CACHE_FILE);
        if (Files.isRegularFile(cache)) {
            return Files.readAllLines(cache, StandardCharsets.UTF_8).stream().filter(line -> !line.isBlank()).toList();
        }
        Path client = versionDir.resolve(CLIENT_JAR);
        if (!Files.isRegularFile(client)) {
            return List.of();
        }
        List<String> files = new ArrayList<>();
        try (ZipFile jar = new ZipFile(client.toFile())) {
            Enumeration<? extends ZipEntry> entries = jar.entries();
            while (entries.hasMoreElements()) {
                String path = assetPath(entries.nextElement());
                if (path != null) {
                    files.add(path);
                }
            }
        }
        Files.write(cache, files, StandardCharsets.UTF_8);
        return files;
    }

    /**
     * The translation keys of the client jar's {@code en_us.json}, sorted (cached as {@code vanilla-lang.txt}); none
     * without a client jar. Texts are left out: only the keys are offered.
     */
    static List<String> translationKeys(Path versionDir) throws IOException {
        Path cache = versionDir.resolve(LANG_CACHE_FILE);
        if (Files.isRegularFile(cache)) {
            return Files.readAllLines(cache, StandardCharsets.UTF_8).stream().filter(line -> !line.isBlank()).toList();
        }
        Path client = versionDir.resolve(CLIENT_JAR);
        if (!Files.isRegularFile(client)) {
            return List.of();
        }
        List<String> keys;
        try (ZipFile jar = new ZipFile(client.toFile())) {
            ZipEntry entry = jar.getEntry(DEFAULT_LANG);
            if (entry == null) {
                keys = List.of();
            } else {
                try (Reader in = new InputStreamReader(jar.getInputStream(entry), StandardCharsets.UTF_8)) {
                    keys = JsonParser.parseReader(in).getAsJsonObject().keySet().stream().sorted().toList();
                }
            }
        }
        Files.write(cache, keys, StandardCharsets.UTF_8);
        return keys;
    }

    /** Hands every vanilla JSON asset (and {@code .mcmeta}) of the client jar to {@code visitor}, with its path relative to {@code assets/}. */
    static void readAssetJsonFiles(Path versionDir, JsonFileVisitor visitor) throws IOException {
        Path client = versionDir.resolve(CLIENT_JAR);
        if (!Files.isRegularFile(client)) {
            return;
        }
        try (ZipFile jar = new ZipFile(client.toFile())) {
            Enumeration<? extends ZipEntry> entries = jar.entries();
            while (entries.hasMoreElements()) {
                ZipEntry entry = entries.nextElement();
                String path = assetPath(entry);
                if (path != null && (path.endsWith(".json") || path.endsWith(".mcmeta"))) {
                    try (InputStream in = jar.getInputStream(entry)) {
                        visitor.visit(path, in);
                    }
                }
            }
        }
    }

    /**
     * The bytes of one entry of the vanilla packs, by its path in the jar ({@code data/minecraft/recipe/stick.json},
     * {@code assets/minecraft/models/block/stone.json}): {@code data/} from the game jar the data generator extracted or
     * the server jar (nested in it since 1.18), {@code assets/} from the client jar.
     *
     * @throws IOException if the jar is missing or has no such entry
     */
    static byte[] entry(Path versionDir, String path) throws IOException {
        if (path.startsWith(ASSETS)) {
            Path client = versionDir.resolve(CLIENT_JAR);
            if (!Files.isRegularFile(client)) {
                throw new IOException("No client jar in " + versionDir);
            }
            try (ZipFile jar = new ZipFile(client.toFile())) {
                ZipEntry entry = jar.getEntry(path);
                if (entry == null || entry.isDirectory()) {
                    throw new IOException("The client jar has no " + path);
                }
                try (InputStream in = jar.getInputStream(entry)) {
                    return in.readAllBytes();
                }
            }
        }
        if (!path.startsWith(DATA)) {
            throw new IOException("Not a vanilla data or asset file: " + path);
        }
        Optional<Path> extracted = extractedGameJar(versionDir.resolve("work").resolve("versions"));
        Path jarPath = extracted.orElse(versionDir.resolve("server.jar"));
        if (!Files.isRegularFile(jarPath)) {
            throw new IOException("No server jar in " + versionDir);
        }
        try (ZipFile jar = new ZipFile(jarPath.toFile())) {
            ZipEntry direct = jar.getEntry(path);
            if (direct != null && !direct.isDirectory()) {
                try (InputStream in = jar.getInputStream(direct)) {
                    return in.readAllBytes();
                }
            }
            Enumeration<? extends ZipEntry> entries = jar.entries();
            while (entries.hasMoreElements()) {
                ZipEntry nested = entries.nextElement();
                if (nested.getName().startsWith("META-INF/versions/") && nested.getName().endsWith(".jar")) {
                    try (ZipInputStream in = new ZipInputStream(jar.getInputStream(nested))) {
                        ZipEntry entry;
                        while ((entry = in.getNextEntry()) != null) {
                            if (entry.getName().equals(path) && !entry.isDirectory()) {
                                return in.readAllBytes();
                            }
                        }
                    }
                }
            }
        }
        throw new IOException("The server jar has no " + path);
    }

    /** The path below {@code assets/} of a resource in a namespace folder, or null. */
    private static String assetPath(ZipEntry entry) {
        String name = entry.getName();
        if (entry.isDirectory() || !name.startsWith(ASSETS) || name.indexOf('/', ASSETS.length()) < 0) {
            return null;
        }
        return name.substring(ASSETS.length());
    }

    private static Map<String, byte[]> serverClasses(Path versionDir) throws IOException {
        Optional<Path> extracted = extractedGameJar(versionDir.resolve("work").resolve("versions"));
        Path jarPath = extracted.orElse(versionDir.resolve("server.jar"));
        Map<String, byte[]> classes = new HashMap<>();
        if (!Files.isRegularFile(jarPath)) {
            return classes;
        }
        try (ZipFile jar = new ZipFile(jarPath.toFile())) {
            Enumeration<? extends ZipEntry> entries = jar.entries();
            while (entries.hasMoreElements()) {
                ZipEntry entry = entries.nextElement();
                if (isGameClass(entry)) {
                    try (InputStream in = jar.getInputStream(entry)) {
                        classes.put(className(entry), in.readAllBytes());
                    }
                }
            }
            if (!classes.isEmpty()) {
                return classes;
            }
            entries = jar.entries();
            while (entries.hasMoreElements()) {
                ZipEntry nested = entries.nextElement();
                if (nested.getName().startsWith("META-INF/versions/") && nested.getName().endsWith(".jar")) {
                    try (ZipInputStream in = new ZipInputStream(jar.getInputStream(nested))) {
                        ZipEntry entry;
                        while ((entry = in.getNextEntry()) != null) {
                            if (isGameClass(entry)) {
                                classes.put(className(entry), in.readAllBytes());
                            }
                        }
                    }
                    break;
                }
            }
        }
        return classes;
    }

    private static boolean isGameClass(ZipEntry entry) {
        // com/mojang/math is the game's own too: Quadrant and Transformation codecs (block state rotations, item models)
        return !entry.isDirectory() && (entry.getName().startsWith("net/minecraft/") || entry.getName().startsWith("com/mojang/math/"))
                && entry.getName().endsWith(".class");
    }

    private static String className(ZipEntry entry) {
        return entry.getName().substring(0, entry.getName().length() - ".class".length());
    }

    /** The path below {@code data/} of a vanilla JSON resource, or null for anything else. */
    private static String jsonPath(ZipEntry entry) {
        String name = entry.getName();
        if (entry.isDirectory() || !name.startsWith(DATA) || !name.endsWith(".json") || name.startsWith(FEATURE_PACKS)
                || name.indexOf('/', DATA.length()) < 0) {
            return null;
        }
        return name.substring(DATA.length());
    }

    private static Optional<Path> extractedGameJar(Path versions) throws IOException {
        if (!Files.isDirectory(versions)) {
            return Optional.empty();
        }
        try (Stream<Path> found = Files.walk(versions, 2)) {
            return found.filter(path -> path.getFileName().toString().startsWith("server-")
                    && path.getFileName().toString().endsWith(".jar") && Files.isRegularFile(path)).findFirst();
        }
    }

    /** A pre-bundler jar has {@code data/} itself; a bundler jar has the game jar nested in {@code META-INF/versions/}. */
    private static List<String> fromServerJar(Path serverJar) throws IOException {
        try (ZipFile jar = new ZipFile(serverJar.toFile())) {
            List<String> direct = list(jar);
            if (!direct.isEmpty()) {
                return direct;
            }
            Enumeration<? extends ZipEntry> entries = jar.entries();
            while (entries.hasMoreElements()) {
                ZipEntry entry = entries.nextElement();
                if (entry.getName().startsWith("META-INF/versions/") && entry.getName().endsWith(".jar")) {
                    try (InputStream in = jar.getInputStream(entry)) {
                        return list(new ZipInputStream(in));
                    }
                }
            }
        }
        throw new IOException("The server jar " + serverJar + " contains no data pack");
    }

    private static List<String> list(ZipFile jar) {
        List<String> files = new ArrayList<>();
        Enumeration<? extends ZipEntry> entries = jar.entries();
        while (entries.hasMoreElements()) {
            add(entries.nextElement(), files);
        }
        return files;
    }

    private static List<String> list(ZipInputStream jar) throws IOException {
        List<String> files = new ArrayList<>();
        ZipEntry entry;
        while ((entry = jar.getNextEntry()) != null) {
            add(entry, files);
        }
        return files;
    }

    private static void add(ZipEntry entry, List<String> files) {
        String name = entry.getName();
        // Files directly in data/ (.mcassetsroot) have no namespace and are no resources.
        if (!entry.isDirectory() && name.startsWith(DATA) && name.indexOf('/', DATA.length()) > 0
                && !name.startsWith(FEATURE_PACKS)) {
            files.add(name.substring(DATA.length()));
        }
    }
}
