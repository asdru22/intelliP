package com.asdrucorp.intellip.presenter;

import com.asdrucorp.intellip.gamelog.LogCategory;
import com.asdrucorp.intellip.gamelog.LogEntry;
import com.asdrucorp.intellip.gamelog.LogLevel;
import com.asdrucorp.intellip.gamelog.LogTailer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class ConsolePresenterTest {

    /** Hand-written fake view: records what the presenter pushes. */
    static final class FakeConsoleView implements ConsoleView {
        Listener listener;
        Set<LogCategory> shown;
        Map<LogCategory, Integer> counts = Map.of();
        SessionState state;
        String description;
        final List<ConsoleLine> lines = new ArrayList<>();
        int reveals;

        @Override
        public void setListener(Listener listener) {
            this.listener = listener;
        }

        @Override
        public void setShownCategories(Set<LogCategory> shown) {
            this.shown = shown;
        }

        @Override
        public void setCounts(Map<LogCategory, Integer> counts) {
            this.counts = counts;
        }

        @Override
        public void setSession(SessionState state, String description) {
            this.state = state;
            this.description = description;
        }

        @Override
        public void setLines(List<ConsoleLine> newLines) {
            lines.clear();
            lines.addAll(newLines);
        }

        @Override
        public void appendLines(List<ConsoleLine> newLines) {
            lines.addAll(newLines);
        }

        @Override
        public void reveal() {
            reveals++;
        }

        boolean reloadsEnabled;
        String reloadsReason;

        @Override
        public void setReloadsEnabled(boolean enabled, String reason) {
            reloadsEnabled = enabled;
            reloadsReason = reason;
        }

        List<String> texts() {
            return lines.stream().map(ConsoleLine::text).toList();
        }
    }

    /** Hand-written fake tailer: hands the test the listener the presenter registered. */
    static final class FakeTailers implements LogTailer.Factory {
        Path file;
        LogTailer.Listener listener;
        boolean closed;

        @Override
        public LogTailer start(Path logFile, LogTailer.Listener listener) {
            this.file = logFile;
            this.listener = listener;
            return () -> closed = true;
        }
    }

    private static final Instant NOW = Instant.parse("2026-11-28T03:10:00Z");
    private static final Path LOG = Path.of("game", "logs", "latest.log");

    private final FakeTailers tailers = new FakeTailers();
    private final FakeConsoleView view = new FakeConsoleView();
    private final ConsolePresenter presenter = new ConsolePresenter(tailers, Runnable::run,
            Clock.fixed(NOW, ZoneOffset.UTC), LOG, 100, true, Duration.ofMinutes(30));

    private static LogEntry entry(LogLevel level, String message, String... details) {
        return new LogEntry("03:05:51", "Server thread", level, message, List.of(details));
    }

    private void running() {
        tailers.listener.onFileState(true, NOW.minusSeconds(5));
    }

    @Test
    void followsTheLogAndShowsItsEntries() {
        presenter.attach(view);
        assertThat(tailers.file).isEqualTo(LOG);
        assertThat(view.state).isEqualTo(ConsoleView.SessionState.NONE);

        running();
        tailers.listener.onEntries(List.of(
                entry(LogLevel.INFO, "Saving chunks for level 'ServerLevel[creative fun]'/minecraft:overworld"),
                new LogEntry("03:06:00", "Render thread", LogLevel.INFO, "[System] [CHAT] hello")));

        assertThat(view.texts()).hasSize(2);
        assertThat(view.lines.get(1).category()).isEqualTo(LogCategory.CHAT);
        assertThat(view.lines.get(1).source()).isEqualTo("Render thread/INFO");
        assertThat(view.state).isEqualTo(ConsoleView.SessionState.RUNNING);
        assertThat(view.description).isEqualTo("creative fun");
        assertThat(view.reveals).isEqualTo(1);
        assertThat(view.counts).containsEntry(LogCategory.CHAT, 1).containsEntry(LogCategory.INFO, 1);
    }

    @Test
    void togglesAndTheFilterChooseWhatIsShown() {
        presenter.attach(view);
        tailers.listener.onEntries(List.of(
                entry(LogLevel.INFO, "Loaded 248 advancements"),
                entry(LogLevel.WARN, "Can't keep up!"),
                entry(LogLevel.DEBUG, "noise")));
        assertThat(view.shown).doesNotContain(LogCategory.DEBUG);
        assertThat(view.texts()).containsExactly("Loaded 248 advancements", "Can't keep up!");

        view.listener.onCategoryToggled(LogCategory.INFO, false);
        assertThat(view.texts()).containsExactly("Can't keep up!");

        view.listener.onCategoryToggled(LogCategory.DEBUG, true);
        view.listener.onFilterChanged("NOI");
        assertThat(view.texts()).containsExactly("noise");
        // Counts are per session, whatever is shown.
        assertThat(view.counts).containsEntry(LogCategory.INFO, 1).containsEntry(LogCategory.DEBUG, 1);
    }

    @Test
    void stackFramesAreLeftOutButExceptionMessagesStay() {
        presenter.attach(view);
        tailers.listener.onEntries(List.of(entry(LogLevel.ERROR, "Failed to load function poopy:load",
                "java.lang.IllegalArgumentException: Whilst parsing command on line 4: Unknown command",
                "\tat net.minecraft.commands.functions.CommandFunction.fromLines(CommandFunction.java:78)",
                "\t... 8 more")));

        assertThat(view.texts()).containsExactly("Failed to load function poopy:load\n"
                + "java.lang.IllegalArgumentException: Whilst parsing command on line 4: Unknown command");
    }

    @Test
    void idsOfProjectFilesBecomeLinksThatOpenTheFileAtTheLine() {
        List<ConsoleLine.Link> opened = new ArrayList<>();
        presenter.setLinkObserver(opened::add);
        presenter.attach(view);
        tailers.listener.onEntries(List.of(entry(LogLevel.ERROR, "Failed to load function poopy:load",
                "java.lang.IllegalArgumentException: Whilst parsing command on line 4: Unknown command")));
        assertThat(view.lines.getFirst().links()).isEmpty();

        presenter.setDataPackFiles(List.of("poopy/function/load.mcfunction"));

        ConsoleLine.Link link = view.lines.getFirst().links().getFirst();
        assertThat(link).isEqualTo(new ConsoleLine.Link(24, 34, "poopy:load", "poopy/function/load.mcfunction", 4));
        view.listener.onLinkActivated(link);
        assertThat(opened).containsExactly(link);
    }

    @Test
    void aRestartedGameStartsTheConsoleOver() {
        presenter.attach(view);
        running();
        tailers.listener.onEntries(List.of(entry(LogLevel.INFO, "old")));
        assertThat(view.reveals).isEqualTo(1);

        tailers.listener.onNewSession();
        tailers.listener.onEntries(List.of(entry(LogLevel.INFO, "new")));

        assertThat(view.texts()).containsExactly("new");
        assertThat(view.reveals).isEqualTo(2);
    }

    @Test
    void aStoppedOrSilentGameIsNotRunning() {
        presenter.attach(view);
        tailers.listener.onFileState(true, NOW.minus(Duration.ofHours(2)));
        assertThat(view.state).isEqualTo(ConsoleView.SessionState.ENDED);
        assertThat(view.description).isEqualTo("No output since 01:10");
        assertThat(view.reveals).isZero();

        running();
        tailers.listener.onEntries(List.of(new LogEntry("03:09:59", "Render thread", LogLevel.INFO, "Stopping!")));
        assertThat(view.state).isEqualTo(ConsoleView.SessionState.ENDED);
        assertThat(view.description).startsWith("Minecraft closed at");
    }

    @Test
    void keepsOnlyTheNewestEntries() {
        presenter.attach(view);
        List<LogEntry> many = new ArrayList<>();
        for (int i = 0; i < 150; i++) {
            many.add(entry(LogLevel.INFO, "line " + i));
        }
        tailers.listener.onEntries(many);

        assertThat(view.lines).hasSizeLessThanOrEqualTo(100);
        assertThat(view.texts().getLast()).isEqualTo("line 149");
        assertThat(view.counts.get(LogCategory.INFO)).isEqualTo(view.lines.size());
    }

    @Test
    void clearEmptiesTheConsoleAndCloseStopsFollowing() {
        presenter.attach(view);
        tailers.listener.onEntries(List.of(entry(LogLevel.WARN, "x")));
        view.listener.onClearRequested();
        assertThat(view.lines).isEmpty();
        assertThat(view.counts).isEmpty();

        presenter.close();
        assertThat(tailers.closed).isTrue();
    }

    @Test
    void aTurnedOffConsoleFollowsNothing() {
        try (ConsolePresenter off = new ConsolePresenter(tailers, Runnable::run, Clock.systemUTC(), null, 100, true, Duration.ofMinutes(30))) {
            off.attach(view);
            assertThat(tailers.listener).isNull();
            assertThat(view.state).isEqualTo(ConsoleView.SessionState.NONE);
            assertThat(view.reloadsEnabled).isFalse();
        }
    }

    /** Hand-written fake keyboard: records what the presenter types. */
    static final class FakeKeyboard implements GameKeyboard {
        final List<List<Stroke>> played = new ArrayList<>();
        boolean windowOpen = true;

        @Override
        public boolean supported() {
            return true;
        }

        @Override
        public boolean play(List<Stroke> strokes) {
            played.add(strokes);
            return windowOpen;
        }

        /** What was played, without waits and the screen handling around it. */
        List<Stroke> keys(int index) {
            return played.get(index).stream().filter(stroke -> !(stroke instanceof Stroke.Wait
                    || stroke instanceof Stroke.LeaveScreens || stroke instanceof Stroke.RestorePause)).toList();
        }
    }

    private ConsolePresenter withKeyboard(FakeKeyboard keyboard, Path gameDirectory) {
        return new ConsolePresenter(tailers, keyboard, Runnable::run, Runnable::run, Runnable::run, Clock.fixed(NOW, ZoneOffset.UTC),
                gameDirectory.resolve("logs").resolve("latest.log"), 100, true, Duration.ofMinutes(30));
    }

    private void inWorld() {
        running();
        tailers.listener.onEntries(List.of(entry(LogLevel.INFO, "Saving chunks for level 'ServerLevel[test]'/minecraft:overworld")));
    }

    @Test
    void reloadsNeedARunningGameInAWorld(@TempDir Path game) {
        try (ConsolePresenter withGame = withKeyboard(new FakeKeyboard(), game)) {
            withGame.attach(view);
            assertThat(view.reloadsEnabled).isFalse();
            assertThat(view.reloadsReason).isEqualTo("Minecraft is not running");

            running();
            assertThat(view.reloadsReason).isEqualTo("Open a world in Minecraft first");

            inWorld();
            assertThat(view.reloadsEnabled).isTrue();

            try (ConsolePresenter withoutKeyboard = new ConsolePresenter(tailers, Runnable::run,
                    Clock.fixed(NOW, ZoneOffset.UTC), LOG, 100, true, Duration.ofMinutes(30))) {
                withoutKeyboard.attach(view);
                inWorld();
                assertThat(view.reloadsReason).isEqualTo("Only available on Windows for now");
            }
        }
    }

    @Test
    void reloadTypesInTheChatAndF3TUsesTheBindingsOfOptionsTxt(@TempDir Path game) throws Exception {
        Files.writeString(game.resolve("options.txt"), """
                key_key.chat:key.keyboard.y
                key_key.debug.modifier:key.keyboard.f4
                key_key.debug.reloadResourcePacks:key.keyboard.r
                """);
        FakeKeyboard keyboard = new FakeKeyboard();
        try (ConsolePresenter withGame = withKeyboard(keyboard, game)) {
            withGame.attach(view);
            inWorld();

            view.listener.onReloadDataPacks();
            view.listener.onReloadResourcePacks();

            assertThat(keyboard.keys(0)).containsExactly(new GameKeyboard.Stroke.Press("key.keyboard.y"),
                    new GameKeyboard.Stroke.Type("/reload"), new GameKeyboard.Stroke.Press("key.keyboard.enter"));
            assertThat(keyboard.keys(1)).containsExactly(new GameKeyboard.Stroke.Chord("key.keyboard.f4", "key.keyboard.r"));
            assertThat(view.reloadsEnabled).isTrue();
        }
    }

    @Test
    void openScreensAreClosedFirstAndThePauseMenuRestoredAfter(@TempDir Path game) {
        // No options.txt: the game's default bindings.
        FakeKeyboard keyboard = new FakeKeyboard();
        try (ConsolePresenter withGame = withKeyboard(keyboard, game)) {
            withGame.attach(view);
            inWorld();

            view.listener.onReloadResourcePacks();

            List<GameKeyboard.Stroke> played = keyboard.played.getFirst();
            assertThat(played.getFirst()).isEqualTo(new GameKeyboard.Stroke.LeaveScreens());
            assertThat(played.getLast()).isEqualTo(new GameKeyboard.Stroke.RestorePause());
            assertThat(keyboard.keys(0)).containsExactly(new GameKeyboard.Stroke.Chord("key.keyboard.f3", "key.keyboard.t"));
        }
    }

    @Test
    void aMissingGameWindowIsReportedInTheConsole(@TempDir Path game) {
        FakeKeyboard keyboard = new FakeKeyboard();
        keyboard.windowOpen = false;
        try (ConsolePresenter withGame = withKeyboard(keyboard, game)) {
            withGame.attach(view);
            inWorld();

            view.listener.onReloadDataPacks();

            ConsoleLine notice = view.lines.getLast();
            assertThat(notice.text()).isEqualTo("No Minecraft window found to send /reload to.");
            assertThat(notice.category()).isEqualTo(LogCategory.WARN);
            assertThat(view.reloadsEnabled).isTrue();
        }
    }
}
