package com.asdrucorp.intellip.gamelog;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class GameOptionsTest {

    @Test
    void readsTheKeyBindings() {
        GameOptions options = GameOptions.parse(List.of(
                "version:4671",
                "pauseOnLostFocus:false",
                "key_key.chat:key.keyboard.y",
                "key_key.debug.modifier:key.keyboard.f4",
                "key_key.debug.reloadResourcePacks:key.keyboard.r"));

        assertThat(options).isEqualTo(new GameOptions("key.keyboard.y", "key.keyboard.f4", "key.keyboard.r"));
    }

    @Test
    void unboundKeysAndMouseButtonsKeepTheDefaults() {
        GameOptions options = GameOptions.parse(List.of(
                "key_key.chat:key.keyboard.unknown",
                "key_key.debug.modifier:key.mouse.middle"));

        assertThat(options).isEqualTo(GameOptions.DEFAULTS);
    }

    @Test
    void aGameDirectoryWithoutOptionsHasTheDefaults(@TempDir Path game) throws Exception {
        assertThat(GameOptions.read(game)).isEqualTo(GameOptions.DEFAULTS);
    }
}
