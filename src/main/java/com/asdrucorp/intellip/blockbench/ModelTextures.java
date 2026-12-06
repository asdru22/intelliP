package com.asdrucorp.intellip.blockbench;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;

/**
 * Block and item models of resource packs ({@code assets/<ns>/models/**.json}) and the textures they name. Blockbench's
 * web app has no file system, so the textures a model names are read here and handed to it as data URLs, and the
 * textures painted in it are written back as PNG files.
 *
 * <p>A model names a texture by resource location ({@code brt:item/minigun}, {@code block/stone} for
 * {@code minecraft:}), which is {@code assets/<ns>/textures/<path>.png} in some resource pack. The model's own pack is
 * searched first, then the project's other resource packs. Vanilla textures live in the game's client jar, which the
 * IDE never downloads, so they stay missing.
 */
public final class ModelTextures {

    private static final String PNG_DATA_URL = "data:image/png;base64,";

    /** Reads and writes textures; {@link #store} does it off the caller's thread, a lambda in tests. */
    public interface Store {
        /** The textures {@code modelText} names that exist: resource location → PNG data URL. */
        CompletableFuture<Map<String, String>> load(Path model, String modelText, List<Path> resourcePacks);

        /** Writes {@code png} as the texture at {@code location}; completes with the file written. */
        CompletableFuture<Path> save(Path model, String location, byte[] png, List<Path> resourcePacks);
    }

    private ModelTextures() {
    }

    /** A {@link Store} that reads and writes on {@code executor}. */
    public static Store store(Executor executor) {
        return new Store() {
            @Override
            public CompletableFuture<Map<String, String>> load(Path model, String modelText, List<Path> resourcePacks) {
                return CompletableFuture.supplyAsync(() -> ModelTextures.load(model, modelText, resourcePacks), executor);
            }

            @Override
            public CompletableFuture<Path> save(Path model, String location, byte[] png, List<Path> resourcePacks) {
                return CompletableFuture.supplyAsync(() -> {
                    try {
                        return ModelTextures.save(model, location, png, resourcePacks);
                    } catch (IOException e) {
                        throw new UncheckedIOException(e);
                    }
                }, executor);
            }
        };
    }

    /**
     * Whether {@code file} is a model of a resource pack: a {@code .json} file below {@code assets/<ns>/models/}. The
     * innermost {@code assets} folder counts, so a project nested in another folder called {@code assets} still works.
     */
    public static boolean isModel(Path file) {
        return file != null && file.getFileName() != null
                && file.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".json")
                && assetsRoot(file).isPresent();
    }

    /** The {@code assets} folder a model belongs to. */
    static Optional<Path> assetsRoot(Path model) {
        int count = model.getNameCount();
        for (int i = count - 4; i >= 0; i--) {
            if (model.getName(i).toString().equals("assets") && model.getName(i + 2).toString().equals("models")) {
                Path root = model.getRoot();
                Path assets = model.subpath(0, i + 1);
                return Optional.of(root == null ? assets : root.resolve(assets));
            }
        }
        return Optional.empty();
    }

    /**
     * The texture resource locations {@code modelText} names, normalized to {@code namespace:path}. References to
     * other keys ({@code #side}) are not locations. Invalid JSON names none.
     */
    static List<String> locations(String modelText) {
        List<String> locations = new ArrayList<>();
        JsonObject textures;
        try {
            JsonElement root = JsonParser.parseString(modelText);
            if (!root.isJsonObject() || !root.getAsJsonObject().has("textures")
                    || !root.getAsJsonObject().get("textures").isJsonObject()) {
                return locations;
            }
            textures = root.getAsJsonObject().getAsJsonObject("textures");
        } catch (RuntimeException e) {
            return locations;
        }
        for (Map.Entry<String, JsonElement> entry : textures.entrySet()) {
            JsonElement value = entry.getValue();
            if (value.isJsonPrimitive() && value.getAsJsonPrimitive().isString()) {
                normalize(value.getAsString()).filter(location -> !locations.contains(location))
                        .ifPresent(locations::add);
            }
        }
        return locations;
    }

    /** {@code block/stone} → {@code minecraft:block/stone}; empty for references ({@code #side}) and invalid ids. */
    public static Optional<String> normalize(String location) {
        if (location == null || location.isBlank() || location.startsWith("#")) {
            return Optional.empty();
        }
        int colon = location.indexOf(':');
        String namespace = colon < 0 ? "minecraft" : location.substring(0, colon);
        String path = colon < 0 ? location : location.substring(colon + 1);
        if (namespace.isEmpty() || path.isEmpty() || !namespace.matches("[a-z0-9_.-]+")
                || !path.matches("[a-z0-9_./-]+") || path.contains("..") || path.startsWith("/")) {
            return Optional.empty();
        }
        return Optional.of(namespace + ":" + path);
    }

    /** {@code ns:path} → {@code ns/textures/path.png}, relative to an {@code assets} folder. */
    static String assetPath(String location) {
        int colon = location.indexOf(':');
        return location.substring(0, colon) + "/textures/" + location.substring(colon + 1) + ".png";
    }

    /** The textures {@code modelText} names that exist: resource location → PNG data URL. */
    public static Map<String, String> load(Path model, String modelText, List<Path> resourcePacks) {
        Map<String, String> textures = new LinkedHashMap<>();
        for (String location : locations(modelText)) {
            find(model, location, resourcePacks).ifPresent(file -> {
                try {
                    textures.put(location, PNG_DATA_URL + Base64.getEncoder().encodeToString(Files.readAllBytes(file)));
                } catch (IOException e) {
                    // An unreadable texture shows as missing, like one that does not exist.
                }
            });
        }
        return textures;
    }

    /**
     * Writes {@code png} as the texture at {@code location}: over the file the model's textures were read from, or,
     * for a texture no pack has yet, into the model's own pack.
     */
    public static Path save(Path model, String location, byte[] png, List<Path> resourcePacks) throws IOException {
        String normalized = normalize(location)
                .orElseThrow(() -> new IOException("Not a texture location: " + location));
        Path file = find(model, normalized, resourcePacks).orElse(null);
        if (file == null) {
            Path assets = assetsRoot(model).orElseThrow(() -> new IOException(model + " is not a resource pack model"));
            file = assets.resolve(assetPath(normalized)).normalize();
            if (!file.startsWith(assets)) {
                throw new IOException("Not a texture location: " + location);
            }
            Files.createDirectories(file.getParent());
        }
        Files.write(file, png);
        return file;
    }

    /** The existing PNG of {@code location}: in the model's own pack first, then in the project's resource packs. */
    static Optional<Path> find(Path model, String location, List<Path> resourcePacks) {
        List<Path> roots = new ArrayList<>();
        assetsRoot(model).ifPresent(roots::add);
        for (Path pack : resourcePacks) {
            Path assets = pack.resolve("assets");
            if (!roots.contains(assets)) {
                roots.add(assets);
            }
        }
        String relative = assetPath(location);
        for (Path assets : roots) {
            Path file = assets.resolve(relative).normalize();
            if (file.startsWith(assets) && Files.isRegularFile(file)) {
                return Optional.of(file);
            }
        }
        return Optional.empty();
    }
}
