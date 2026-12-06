package com.asdrucorp.intellip.minecraft;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

public class LauncherSoundsTest {

    /** A launcher install with one asset index holding two sounds and the vanilla sounds.json. */
    public static Path install(Path game) throws IOException {
        Path objects = game.resolve("assets/objects");
        write(objects.resolve("aa/aa11"), "OggS");
        write(objects.resolve("cc/cc33"), """
                {"entity.zombie.ambient": {"sounds": ["mob/zombie/say1"], "subtitle": "subtitles.entity.zombie.ambient"}}
                """);
        write(game.resolve("assets/indexes/36.json"), """
                {"objects": {
                  "minecraft/sounds/mob/zombie/say1.ogg": {"hash": "aa11", "size": 4},
                  "minecraft/sounds/mob/zombie/say2.ogg": {"hash": "bb22", "size": 4},
                  "minecraft/sounds.json": {"hash": "cc33", "size": 90},
                  "minecraft/lang/de_de.json": {"hash": "dd44", "size": 1}
                }}
                """);
        write(game.resolve("versions/26.3/26.3.json"), "{\"assetIndex\": {\"id\": \"36\"}}");
        return game;
    }

    private static void write(Path file, String text) throws IOException {
        Files.createDirectories(file.getParent());
        Files.writeString(file, text);
    }

    @Test
    void readsTheVersionsIndex(@TempDir Path dir) throws IOException {
        LauncherSounds sounds = LauncherSounds.load(install(dir), "26.3");

        assertThat(sounds.indexId()).isEqualTo("36");
        assertThat(sounds.files()).containsExactly("minecraft:mob/zombie/say1", "minecraft:mob/zombie/say2");
        assertThat(sounds.file("minecraft:mob/zombie/say1")).contains(dir.resolve("assets/objects/aa/aa11"));
        assertThat(sounds.file("mob/zombie/say2")).as("not downloaded").isEmpty();
        assertThat(sounds.event("minecraft:entity.zombie.ambient").orElseThrow().subtitle())
                .isEqualTo("subtitles.entity.zombie.ambient");
    }

    @Test
    void unknownVersionTakesTheNewestIndex(@TempDir Path dir) throws IOException {
        assertThat(LauncherSounds.load(install(dir), "1.0").indexId()).isEqualTo("36");
    }

    @Test
    void noInstallGivesNothing(@TempDir Path dir) {
        assertThat(LauncherSounds.load(dir, "26.3").isEmpty()).isTrue();
        assertThat(LauncherSounds.load(null, "26.3")).isSameAs(LauncherSounds.EMPTY);
    }
}
