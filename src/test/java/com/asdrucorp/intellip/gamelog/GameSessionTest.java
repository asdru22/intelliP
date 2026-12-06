package com.asdrucorp.intellip.gamelog;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class GameSessionTest {

    private final GameSession session = new GameSession();

    private void accept(String thread, String message) {
        session.accept(new LogEntry("00:00:00", thread, LogLevel.INFO, message));
    }

    @Test
    void followsTheWorldFromLoadToExit() {
        accept("Server thread", "Starting integrated minecraft server version 26.4 Pre-Release 2");
        accept("Server thread", "Saving chunks for level 'ServerLevel[creative fun]'/minecraft:overworld");

        assertThat(session.world()).contains("creative fun");
        assertThat(session.version()).contains("26.4 Pre-Release 2");
        assertThat(session.stopped()).isFalse();

        accept("Server thread", "Stopping server");
        assertThat(session.world()).isEmpty();

        accept("Render thread", "Stopping!");
        assertThat(session.stopped()).isTrue();
    }

    @Test
    void understandsOlderVersionsAndServers() {
        accept("Server thread", "Preparing level \"My World\"");
        assertThat(session.world()).contains("My World");

        accept("Render thread", "Connecting to mc.example.net, 25565");
        assertThat(session.world()).contains("mc.example.net");
    }

    @Test
    void aCrashStopsTheSession() {
        accept("Render thread", "#@!@# Game crashed! Crash report saved to: #@!@# C:\\crash.txt");
        assertThat(session.stopped()).isTrue();

        session.reset();
        assertThat(session.stopped()).isFalse();
    }
}
