package com.asdrucorp.intellip.gamelog;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class PollingLogTailerTest {

    /** Records what the tailer reports, as strings in order. File states are recorded when existence changes. */
    static final class Recorder implements LogTailer.Listener {
        final List<String> events = new ArrayList<>();
        Boolean exists;

        @Override
        public void onNewSession() {
            events.add("new session");
        }

        @Override
        public void onEntries(List<LogEntry> entries) {
            entries.forEach(entry -> events.add(entry.level() + " " + entry.message()
                    + (entry.details().isEmpty() ? "" : " +" + entry.details().size())));
        }

        @Override
        public void onFileState(boolean exists, Instant lastModified) {
            if (!Boolean.valueOf(exists).equals(this.exists)) {
                this.exists = exists;
                events.add(exists ? "exists" : "missing");
            }
        }

        List<String> take() {
            List<String> taken = List.copyOf(events);
            events.clear();
            return taken;
        }
    }

    @TempDir
    Path temp;

    private final Recorder recorder = new Recorder();

    private void append(Path file, String text) throws IOException {
        Files.writeString(file, text, StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
    }

    @Test
    void readsTheWholeLogThenFollowsWhatIsAppended() throws IOException {
        Path log = temp.resolve("latest.log");
        append(log, """
                [10:00:00] [main/INFO]: Booting
                [10:00:01] [main/WARN]: Careful
                """);
        try (PollingLogTailer tailer = PollingLogTailer.manual(log, recorder)) {

            tailer.poll();
            // The last entry waits for possible detail lines until a poll finds nothing new.
            assertThat(recorder.take()).containsExactly("exists", "INFO Booting");
            tailer.poll();
            assertThat(recorder.take()).containsExactly("WARN Careful");

            append(log, """
                    [10:00:02] [Server thread/ERROR]: Failed
                    java.lang.Exception: boom
                    \tat x.y(Z.java:1)
                    """);
            tailer.poll();
            tailer.poll();
            assertThat(recorder.take()).containsExactly("ERROR Failed +2");
        }
    }

    @Test
    void holdsBackAHalfWrittenLine() throws IOException {
        Path log = temp.resolve("latest.log");
        append(log, "[10:00:00] [main/INFO]: Hel");
        try (PollingLogTailer tailer = PollingLogTailer.manual(log, recorder)) {
            tailer.poll();
            tailer.poll();
            assertThat(recorder.take()).containsExactly("exists");

            append(log, "lo\r\n");
            tailer.poll();
            tailer.poll();
            assertThat(recorder.take()).containsExactly("INFO Hello");
        }
    }

    @Test
    void aReplacedLogIsANewSession() throws IOException {
        Path log = temp.resolve("latest.log");
        append(log, """
                [10:00:00] [main/INFO]: First game started
                [10:00:05] [Render thread/INFO]: Stopping!
                """);
        try (PollingLogTailer tailer = PollingLogTailer.manual(log, recorder)) {
            tailer.poll();
            tailer.poll();
            recorder.take();

            // The game restarts: the old log is compressed away and a new one written, longer than before.
            Files.delete(log);
            tailer.poll();
            append(log, "[11:30:00] [main/INFO]: Second game started, with a much longer first line than before\n");
            tailer.poll();
            tailer.poll();

            assertThat(recorder.take()).containsExactly("missing", "exists", "new session",
                    "INFO Second game started, with a much longer first line than before");
        }
    }

    @Test
    void aLogRewrittenInPlaceIsANewSession() throws IOException {
        Path log = temp.resolve("latest.log");
        append(log, "[10:00:00] [main/INFO]: First\n");
        try (PollingLogTailer tailer = PollingLogTailer.manual(log, recorder)) {
            tailer.poll();
            tailer.poll();
            recorder.take();

            Files.writeString(log, "[11:00:00] [main/INFO]: Second, written over the first one\n", StandardCharsets.UTF_8);
            tailer.poll();
            tailer.poll();

            assertThat(recorder.take()).contains("new session", "INFO Second, written over the first one");
        }
    }

    @Test
    void aMissingLogIsReportedOnce() {
        try (PollingLogTailer tailer = PollingLogTailer.manual(temp.resolve("latest.log"), recorder)) {
            tailer.poll();
            tailer.poll();
            assertThat(recorder.take()).containsExactly("missing");
        }
    }

    @Test
    void aHugeLogIsReadFromItsTail() throws IOException {
        Path log = temp.resolve("latest.log");
        StringBuilder text = new StringBuilder();
        int i = 0;
        while (text.length() < PollingLogTailer.MAX_INITIAL_BYTES + 10_000) {
            text.append("[10:00:00] [main/INFO]: line ").append(i++).append('\n');
        }
        append(log, text.toString());
        try (PollingLogTailer tailer = PollingLogTailer.manual(log, recorder)) {
            tailer.poll();
            tailer.poll();

            List<String> events = recorder.take();
            assertThat(events.get(1)).startsWith("INFO line ").isNotEqualTo("INFO line 0");
            assertThat(events.getLast()).isEqualTo("INFO line " + (i - 1));
            assertThat(events.subList(1, events.size())).allMatch(event -> event.matches("INFO line \\d+"));
        }
    }
}
