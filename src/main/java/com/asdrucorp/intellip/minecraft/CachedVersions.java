package com.asdrucorp.intellip.minecraft;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.stream.Stream;

/**
 * The versions cached next to each other in {@code ~/.intellip/minecraft/}, ordered by the game's own data version
 * ({@code world_version} of the {@code version.json} each jar ships, which grows with every snapshot), so a version's
 * schema can be compared with the newest older one.
 */
final class CachedVersions {

    private CachedVersions() {
    }

    /**
     * The newest version older than the one in {@code versionDir} that has {@code file} cached, or empty.
     *
     * @param versionDir {@code <cache>/<version>}
     * @param file       the file the older version must have ({@code vanilla-json-schema.json})
     */
    static Optional<Path> previous(Path versionDir, String file) {
        OptionalLong own = worldVersion(versionDir);
        Path cacheDir = versionDir.getParent();
        if (own.isEmpty() || cacheDir == null || !Files.isDirectory(cacheDir)) {
            return Optional.empty();
        }
        try (Stream<Path> dirs = Files.list(cacheDir)) {
            return dirs.filter(dir -> !dir.equals(versionDir) && Files.isRegularFile(dir.resolve(file)))
                    .filter(dir -> worldVersion(dir).orElse(Long.MAX_VALUE) < own.getAsLong())
                    .max(Comparator.comparingLong(dir -> worldVersion(dir).orElse(Long.MIN_VALUE)));
        } catch (IOException e) {
            return Optional.empty();
        }
    }

    /** The data version in {@code <dir>/version.json}, or empty when it is missing or unreadable. */
    static OptionalLong worldVersion(Path versionDir) {
        Path json = versionDir.resolve("version.json");
        if (!Files.isRegularFile(json)) {
            return OptionalLong.empty();
        }
        try (Reader reader = Files.newBufferedReader(json, StandardCharsets.UTF_8)) {
            JsonObject version = JsonParser.parseReader(reader).getAsJsonObject();
            return version.has("world_version")
                    ? OptionalLong.of(version.get("world_version").getAsLong()) : OptionalLong.empty();
        } catch (IOException | RuntimeException e) {
            return OptionalLong.empty();
        }
    }
}
