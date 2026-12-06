package com.asdrucorp.intellip.project;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

class NewFileExtensionsTest {

    @TempDir
    Path dir;

    @Test
    void dataPackFoldersPickTheExtension() {
        Path ns = dir.resolve("datapack/data/ns");

        assertThat(NewFileExtensions.forNewFile(ns.resolve("function"), "tick")).isEqualTo(".mcfunction");
        assertThat(NewFileExtensions.forNewFile(ns.resolve("functions/util"), "math")).isEqualTo(".mcfunction");
        assertThat(NewFileExtensions.forNewFile(ns.resolve("structure"), "house")).isEqualTo(".nbt");
        assertThat(NewFileExtensions.forNewFile(ns.resolve("advancement"), "root")).isEqualTo(".json");
        assertThat(NewFileExtensions.forNewFile(ns.resolve("tags/function"), "load")).isEqualTo(".json");
        assertThat(NewFileExtensions.forNewFile(ns.resolve("worldgen/biome"), "dunes")).isEqualTo(".json");
    }

    @Test
    void resourcePackFoldersPickTheExtension() {
        Path ns = dir.resolve("resourcepack/assets/ns");

        assertThat(NewFileExtensions.forNewFile(ns.resolve("textures/item"), "ruby")).isEqualTo(".png");
        assertThat(NewFileExtensions.forNewFile(ns.resolve("sounds"), "ding")).isEqualTo(".ogg");
        assertThat(NewFileExtensions.forNewFile(ns.resolve("models/item"), "ruby")).isEqualTo(".json");
        assertThat(NewFileExtensions.forNewFile(ns.resolve("shaders/core"), "glow")).isEmpty();
    }

    @Test
    void foldersTypedInTheNameCount() {
        Path ns = dir.resolve("datapack/data/ns");

        assertThat(NewFileExtensions.forNewFile(ns, "function/util/sqrt")).isEqualTo(".mcfunction");
        assertThat(NewFileExtensions.forNewFile(ns, "loot_table\\chest")).isEqualTo(".json");
    }

    @Test
    void aDotATrailingSeparatorOrNoCategoryAddsNothing() {
        Path ns = dir.resolve("datapack/data/ns");

        assertThat(NewFileExtensions.forNewFile(ns.resolve("function"), "notes.txt")).isEmpty();
        assertThat(NewFileExtensions.forNewFile(ns.resolve("function"), ".gitkeep")).isEmpty();
        assertThat(NewFileExtensions.forNewFile(ns.resolve("function"), "util/")).isEmpty();
        assertThat(NewFileExtensions.forNewFile(ns, "readme")).isEmpty();
        assertThat(NewFileExtensions.forNewFile(dir.resolve("datapack"), "pack")).isEmpty();
        assertThat(NewFileExtensions.forNewFile(dir, "notes")).isEmpty();
    }

    @Test
    void theDataFolderNextToPackMcmetaWins() throws IOException {
        // A project inside a folder called "data", and a "data" folder inside a function folder.
        Path pack = Files.createDirectories(dir.resolve("data/project/datapack"));
        Files.writeString(pack.resolve("pack.mcmeta"), "{}");
        Path function = pack.resolve("data/ns/function/data/x");

        assertThat(NewFileExtensions.forNewFile(function, "tick")).isEqualTo(".mcfunction");
    }
}
