package com.asdrucorp.intellip.update;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

class UpdateStateStoreTest {

    @Test
    void missingFileGivesDefaults(@TempDir Path dir) {
        assertThat(new UpdateStateStore(dir.resolve("state.json")).load()).isEqualTo(UpdateState.DEFAULT);
    }

    @Test
    void savedStateReadsBack(@TempDir Path dir) {
        UpdateStateStore store = new UpdateStateStore(dir.resolve("sub").resolve("state.json"));
        UpdateState state = new UpdateState(false, "0.2.57", Instant.parse("2026-12-06T10:00:00Z"));
        store.save(state);
        assertThat(store.load()).isEqualTo(state);
    }

    @Test
    void brokenFileGivesDefaults(@TempDir Path dir) throws IOException {
        Path file = Files.writeString(dir.resolve("state.json"), "{\"checkOnStartup\": \"no\", \"lastCheck\": \"x\"");
        assertThat(new UpdateStateStore(file).load()).isEqualTo(UpdateState.DEFAULT);
        Files.writeString(file, "{\"checkOnStartup\": \"no\", \"lastCheck\": \"x\"}");
        assertThat(new UpdateStateStore(file).load()).isEqualTo(UpdateState.DEFAULT);
    }
}
