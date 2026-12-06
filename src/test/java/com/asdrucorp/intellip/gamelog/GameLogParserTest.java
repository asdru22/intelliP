package com.asdrucorp.intellip.gamelog;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class GameLogParserTest {

    private final GameLogParser parser = new GameLogParser();

    @Test
    void parsesTheVanillaHeader() {
        parser.feed("[02:38:24] [Render thread/INFO]: [System] [CHAT] poopy pack loaded");
        LogEntry entry = parser.flush().orElseThrow();

        assertThat(entry.time()).isEqualTo("02:38:24");
        assertThat(entry.thread()).isEqualTo("Render thread");
        assertThat(entry.level()).isEqualTo(LogLevel.INFO);
        assertThat(entry.message()).isEqualTo("[System] [CHAT] poopy pack loaded");
        assertThat(entry.chat()).isTrue();
        assertThat(entry.category()).isEqualTo(LogCategory.CHAT);
    }

    @Test
    void linesWithoutHeaderBelongToThePreviousEntry() {
        List<LogEntry> done = parser.feed(List.of(
                "[03:05:51] [Server thread/ERROR]: Failed to load function poopy:load",
                "java.util.concurrent.CompletionException: java.lang.IllegalArgumentException: Whilst parsing command on line 4",
                "\tat java.base/java.util.concurrent.CompletableFuture.encodeThrowable(CompletableFuture.java:359)",
                "[03:05:51] [Server thread/ERROR]: Couldn't load tag minecraft:load"));

        assertThat(done).hasSize(1);
        assertThat(done.getFirst().category()).isEqualTo(LogCategory.ERROR);
        assertThat(done.getFirst().details()).hasSize(2);
        assertThat(parser.flush().orElseThrow().message()).isEqualTo("Couldn't load tag minecraft:load");
        assertThat(parser.flush()).isEmpty();
    }

    @Test
    void understandsModLoaderHeadersAndMilliseconds() {
        parser.feed("[12:00:01.123] [main/WARN] [minecraft/Main]: Something odd");
        LogEntry entry = parser.flush().orElseThrow();

        assertThat(entry.level()).isEqualTo(LogLevel.WARN);
        assertThat(entry.thread()).isEqualTo("main");
        assertThat(entry.message()).isEqualTo("Something odd");
    }

    @Test
    void textBeforeTheFirstHeaderIsAnEntryOfItsOwn() {
        assertThat(parser.feed("Picked up JAVA_TOOL_OPTIONS")).hasValueSatisfying(entry -> {
            assertThat(entry.time()).isEmpty();
            assertThat(entry.category()).isEqualTo(LogCategory.INFO);
        });
    }

    @Test
    void levelsMapToCategories() {
        assertThat(new LogEntry("", "t", LogLevel.FATAL, "x").category()).isEqualTo(LogCategory.ERROR);
        assertThat(new LogEntry("", "t", LogLevel.TRACE, "x").category()).isEqualTo(LogCategory.DEBUG);
        assertThat(new LogEntry("", "t", LogLevel.INFO, "[CHAT] hello").category()).isEqualTo(LogCategory.CHAT);
        assertThat(new LogEntry("", "t", LogLevel.INFO, "says [CHAT] hello").category()).isEqualTo(LogCategory.INFO);
    }
}
