package com.asdrucorp.intellip.project;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;

import static org.assertj.core.api.Assertions.assertThat;

class MinecraftWorldsTest {

    @TempDir
    Path gameDir;

    @Test
    void listsWorldsWithLevelDatMostRecentFirst() throws IOException {
        Path older = world("Older", 1_000);
        Path newer = world("Newer", 2_000);
        Files.createDirectories(gameDir.resolve("saves/not a world"));

        assertThat(new MinecraftWorlds(gameDir).list())
                .extracting(MinecraftWorld::name, MinecraftWorld::directory)
                .containsExactly(org.assertj.core.groups.Tuple.tuple("Newer", newer),
                        org.assertj.core.groups.Tuple.tuple("Older", older));
    }

    @Test
    void noSavesFolderMeansNoWorlds() {
        assertThat(new MinecraftWorlds(gameDir.resolve("missing")).list()).isEmpty();
    }

    @Test
    void infersGameDirectoryAndPackFoldersFromAWorld() throws IOException {
        Path world = world("Test", 1_000);

        assertThat(MinecraftWorlds.isWorld(world)).isTrue();
        assertThat(MinecraftWorlds.gameDirectoryOf(world)).contains(gameDir.toAbsolutePath().normalize());
        assertThat(MinecraftWorlds.datapacksDirectory(world)).isEqualTo(world.resolve("datapacks"));
        assertThat(MinecraftWorlds.resourcepacksDirectory(world))
                .contains(gameDir.toAbsolutePath().normalize().resolve("resourcepacks"));
    }

    @Test
    void worldOutsideASavesFolderHasNoKnownGameDirectory() throws IOException {
        Path loose = Files.createDirectories(gameDir.resolve("backups/Test"));
        assertThat(MinecraftWorlds.gameDirectoryOf(loose)).isEmpty();
        assertThat(MinecraftWorlds.resourcepacksDirectory(loose)).isEmpty();
    }

    private Path world(String name, long modified) throws IOException {
        Path world = Files.createDirectories(gameDir.resolve("saves").resolve(name));
        Path level = Files.createFile(world.resolve("level.dat"));
        Files.setLastModifiedTime(level, FileTime.fromMillis(modified));
        return world;
    }
}
