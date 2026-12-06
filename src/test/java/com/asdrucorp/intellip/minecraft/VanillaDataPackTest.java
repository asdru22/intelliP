package com.asdrucorp.intellip.minecraft;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.assertj.core.api.Assertions.assertThat;

class VanillaDataPackTest {

    @TempDir
    Path versionDir;

    private static final List<String> GAME_JAR_ENTRIES = List.of(
            "net/minecraft/server/Main.class",
            "data/.mcassetsroot",
            "data/minecraft/advancement/story/root.json",
            "data/minecraft/tags/block/logs.json",
            "data/minecraft/datapacks/bundle/data/minecraft/recipe/bundle.json");

    private static byte[] jar(List<String> names, String nestedName, byte[] nested) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(bytes)) {
            for (String name : names) {
                zip.putNextEntry(new ZipEntry(name));
                zip.closeEntry();
            }
            if (nested != null) {
                zip.putNextEntry(new ZipEntry(nestedName));
                zip.write(nested);
                zip.closeEntry();
            }
        }
        return bytes.toByteArray();
    }

    private static void write(Path file, byte[] bytes) throws IOException {
        Files.createDirectories(file.getParent());
        try (OutputStream out = Files.newOutputStream(file)) {
            out.write(bytes);
        }
    }

    @Test
    void readsTheGameJarNestedInABundlerServerJar() throws IOException {
        byte[] game = jar(GAME_JAR_ENTRIES, null, null);
        write(versionDir.resolve("server.jar"), jar(List.of("version.json", "META-INF/main-class"),
                "META-INF/versions/26.3/server-26.3.jar", game));

        List<String> files = VanillaDataPack.files(versionDir);

        assertThat(files).containsExactly("minecraft/advancement/story/root.json", "minecraft/tags/block/logs.json");
        assertThat(versionDir.resolve(VanillaDataPack.CACHE_FILE)).exists();
    }

    @Test
    void prefersTheGameJarTheDataGeneratorExtracted() throws IOException {
        write(versionDir.resolve("work/versions/26.3/server-26.3.jar"),
                jar(List.of("data/minecraft/loot_table/chests/simple_dungeon.json"), null, null));

        assertThat(VanillaDataPack.files(versionDir)).containsExactly("minecraft/loot_table/chests/simple_dungeon.json");
    }

    @Test
    void readsOldUnbundledJarsAndTheCache() throws IOException {
        write(versionDir.resolve("server.jar"), jar(List.of("data/minecraft/advancements/story/root.json"), null, null));

        assertThat(VanillaDataPack.files(versionDir)).containsExactly("minecraft/advancements/story/root.json");
        Files.delete(versionDir.resolve("server.jar"));
        assertThat(VanillaDataPack.files(versionDir)).containsExactly("minecraft/advancements/story/root.json");
    }
}
