package com.asdrucorp.intellip.minecraft;

import com.asdrucorp.intellip.IntelliPProperties;
import com.asdrucorp.intellip.project.PackFormats;
import com.asdrucorp.intellip.project.VersionCatalog;
import com.google.gson.JsonParser;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * Lists versions from Mojang's manifest and reads pack formats from the game's own {@code version.json}
 * (inside the server jar). Nothing is hand-maintained: a version's formats come from, in order,
 * {@code <cache>/<version>/version.json}, the cached {@code server.jar}, or the first few kilobytes of the
 * official server jar download. The result is cached so the version also works offline afterwards.
 */
@Component
public class MinecraftVersionCatalog implements VersionCatalog {

    private static final Logger log = LoggerFactory.getLogger(MinecraftVersionCatalog.class);
    /** Release time of 1.18, the oldest version whose server jar the IDE knows how to read. */
    private static final Instant OLDEST = Instant.parse("2021-11-30T00:00:00Z");

    private final VersionManifestClient client;
    private final Path cacheDir;
    private volatile VersionManifestClient.Manifest manifest;

    public MinecraftVersionCatalog(VersionManifestClient client, IntelliPProperties properties) {
        this.client = client;
        this.cacheDir = properties.minecraft().resolvedCacheDir();
    }

    @Override
    public Listing versions() throws InterruptedException {
        try {
            VersionManifestClient.Manifest fetched = client.manifest();
            manifest = fetched;
            List<GameVersion> versions = fetched.versions().stream()
                    .filter(v -> v.type().equals("release") || v.type().equals("snapshot"))
                    .filter(v -> !v.releaseTime().isBefore(OLDEST))
                    .map(v -> new GameVersion(v.id(), v.type().equals("snapshot")))
                    .toList();
            return new Listing(versions, fetched.latestRelease(), false);
        } catch (IOException e) {
            log.info("Version manifest unavailable ({}), listing cached versions", e.getMessage());
            List<GameVersion> cached = cachedVersions();
            return new Listing(cached, cached.isEmpty() ? null : cached.getFirst().id(), true);
        }
    }

    @Override
    public PackFormats packFormats(String versionId) throws IOException, InterruptedException {
        Path versionDir = cacheDir.resolve(versionId);
        Path versionJson = versionDir.resolve("version.json");
        if (Files.isRegularFile(versionJson)) {
            return parse(Files.readAllBytes(versionJson));
        }
        byte[] bytes = fromCachedJar(versionDir.resolve("server.jar")).orElse(null);
        if (bytes == null) {
            VersionManifestClient.Manifest known = manifest;
            Optional<VersionManifestClient.ManifestEntry> entry = known == null ? Optional.empty() : known.find(versionId);
            VersionManifestClient.VersionInfo info = entry.isPresent() ? client.version(entry.get()) : client.resolve(versionId);
            bytes = client.readVersionJson(info);
        }
        PackFormats formats = parse(bytes);
        Files.createDirectories(versionDir);
        Files.write(versionJson, bytes);
        return formats;
    }

    private static Optional<byte[]> fromCachedJar(Path jar) throws IOException {
        if (!Files.isRegularFile(jar)) {
            return Optional.empty();
        }
        try (InputStream in = Files.newInputStream(jar)) {
            return VersionManifestClient.versionJsonFromJar(in);
        }
    }

    private static PackFormats parse(byte[] versionJson) {
        return PackFormats.fromVersionJson(JsonParser.parseString(new String(versionJson, StandardCharsets.UTF_8))
                .getAsJsonObject());
    }

    /** Versions with a cached version.json or server.jar, newest first by cache time. */
    private List<GameVersion> cachedVersions() {
        if (!Files.isDirectory(cacheDir)) {
            return List.of();
        }
        try (Stream<Path> dirs = Files.list(cacheDir)) {
            return dirs.filter(dir -> Files.isRegularFile(dir.resolve("version.json"))
                            || Files.isRegularFile(dir.resolve("server.jar")))
                    .sorted(Comparator.comparing(MinecraftVersionCatalog::lastModified).reversed())
                    .map(dir -> new GameVersion(dir.getFileName().toString(), false))
                    .toList();
        } catch (IOException e) {
            return List.of();
        }
    }

    private static long lastModified(Path dir) {
        try {
            return Files.getLastModifiedTime(dir).toMillis();
        } catch (IOException e) {
            return 0;
        }
    }
}
