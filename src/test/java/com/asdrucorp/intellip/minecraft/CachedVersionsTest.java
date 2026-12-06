package com.asdrucorp.intellip.minecraft;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

class CachedVersionsTest {

    @TempDir
    Path cache;

    private Path version(String id, Integer worldVersion, boolean schema) throws IOException {
        Path dir = Files.createDirectories(cache.resolve(id));
        if (worldVersion != null) {
            Files.writeString(dir.resolve("version.json"), "{\"id\": \"" + id + "\", \"world_version\": " + worldVersion + "}");
        }
        if (schema) {
            Files.writeString(dir.resolve("vanilla-json-schema.json"), "{}");
        }
        return dir;
    }

    @Test
    void theNewestOlderVersionWithTheFileIsPicked() throws IOException {
        version("26.1", 4700, true);
        Path previous = version("26.3", 4800, true);
        version("26.2", 4750, false);
        Path current = version("26.4-pre-2", 5132, true);
        version("27.1", 5300, true);

        assertThat(CachedVersions.previous(current, "vanilla-json-schema.json")).contains(previous);
    }

    @Test
    void nothingOlderOrNoVersionFileGivesNothing() throws IOException {
        Path oldest = version("26.1", 4700, true);
        Path unknown = version("snapshot", null, true);

        assertThat(CachedVersions.previous(oldest, "vanilla-json-schema.json")).isEmpty();
        assertThat(CachedVersions.previous(unknown, "vanilla-json-schema.json")).isEmpty();
    }
}
