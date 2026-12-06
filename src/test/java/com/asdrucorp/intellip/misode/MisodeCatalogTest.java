package com.asdrucorp.intellip.misode;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

class MisodeCatalogTest {

    private static final URI URL = URI.create("https://example.invalid/config.json");
    private static final Instant NOW = Instant.parse("2026-11-28T12:00:00Z");

    @TempDir
    Path dir;

    private MisodeCatalog catalog(MisodeCatalog.Fetcher fetcher) {
        return new MisodeCatalog(URL, dir.resolve("misode").resolve("config.json"), Duration.ofDays(1), fetcher,
                Clock.fixed(NOW, ZoneOffset.UTC));
    }

    @Test
    void fetchesAndCaches() {
        AtomicInteger calls = new AtomicInteger();
        MisodeGenerators loaded = catalog(uri -> {
            calls.incrementAndGet();
            return MisodeGeneratorsTest.CONFIG.getBytes(StandardCharsets.UTF_8);
        }).load();
        assertThat(loaded.isEmpty()).isFalse();
        assertThat(dir.resolve("misode/config.json")).exists();
        assertThat(calls).hasValue(1);
    }

    @Test
    void freshCacheSkipsTheNetwork() throws IOException {
        Path cache = Files.createDirectories(dir.resolve("misode")).resolve("config.json");
        Files.writeString(cache, MisodeGeneratorsTest.CONFIG);
        Files.setLastModifiedTime(cache, FileTime.from(NOW.minusSeconds(60)));
        MisodeGenerators loaded = catalog(uri -> {
            throw new AssertionError("no network expected");
        }).load();
        assertThat(loaded.find("/p/data/ns/recipe/a.json", null)).isPresent();
    }

    @Test
    void staleCacheIsUsedWhenOffline() throws IOException {
        Path cache = Files.createDirectories(dir.resolve("misode")).resolve("config.json");
        Files.writeString(cache, MisodeGeneratorsTest.CONFIG);
        Files.setLastModifiedTime(cache, FileTime.from(NOW.minus(Duration.ofDays(30))));
        MisodeGenerators loaded = catalog(uri -> {
            throw new IOException("offline");
        }).load();
        assertThat(loaded.isEmpty()).isFalse();
    }

    @Test
    void nothingAtAllMeansNoGenerators() {
        assertThat(catalog(uri -> {
            throw new IOException("offline");
        }).load().isEmpty()).isTrue();
    }
}
