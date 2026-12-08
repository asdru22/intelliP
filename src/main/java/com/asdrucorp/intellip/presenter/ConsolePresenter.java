package com.asdrucorp.intellip.presenter;

import com.asdrucorp.intellip.IntelliPProperties;
import com.asdrucorp.intellip.gamelog.GameOptions;
import com.asdrucorp.intellip.gamelog.GameSession;
import com.asdrucorp.intellip.gamelog.LogCategory;
import com.asdrucorp.intellip.gamelog.LogEntry;
import com.asdrucorp.intellip.gamelog.LogReference;
import com.asdrucorp.intellip.gamelog.LogTailer;
import com.asdrucorp.intellip.project.MinecraftWorlds;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Deque;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.regex.Pattern;

/**
 * Drives the Minecraft log console: follows {@code <game dir>/logs/latest.log}, which every Minecraft client writes as
 * it runs, whatever the launcher. Shows command feedback and chat (tellraw, say), errors from {@code /reload} and world
 * loads, filtered by the category toggles and the filter text. Ids of the project's data pack files in errors, warnings
 * and chat become links; a function error that names a line opens the function at that line.
 *
 * <p>The reload buttons type {@code /reload} or F3+T into the running game through {@link GameKeyboard}, with the key
 * bindings of its {@code options.txt}.
 *
 * <p>Only the last {@code intellip.console.max-entries} entries are kept. When the game restarts it replaces the log,
 * and the console starts over.
 */
@Component
public class ConsolePresenter implements ConsoleView.Listener, AutoCloseable {

    private static final Logger log = LoggerFactory.getLogger(ConsolePresenter.class);
    private static final Pattern STACK_FRAME = Pattern.compile("^\\s+at \\S|^\\s*\\.\\.\\. \\d+ more\\s*$");
    private static final DateTimeFormatter CLOCK_TIME = DateTimeFormatter.ofPattern("HH:mm", Locale.ROOT);
    private static final DateTimeFormatter LOG_TIME = DateTimeFormatter.ofPattern("HH:mm:ss", Locale.ROOT);
    private static final Set<LogCategory> LINKED = EnumSet.of(LogCategory.ERROR, LogCategory.WARN, LogCategory.CHAT);

    private static final String ENTER = "key.keyboard.enter";
    private static final GameKeyboard.Stroke SHORT_WAIT = new GameKeyboard.Stroke.Wait(Duration.ofMillis(60));
    /** The game opens the chat on its next tick (50 ms), plus room for a slow frame. */
    private static final GameKeyboard.Stroke TICK_WAIT = new GameKeyboard.Stroke.Wait(Duration.ofMillis(200));

    private final LogTailer.Factory tailers;
    private final GameKeyboard keyboard;
    private final Executor background;
    private final UiExecutor ui;
    private final Clock clock;
    /** The log to follow, or null when the console is turned off. */
    private final Path logFile;
    private final int maxEntries;
    private final boolean revealOnSession;
    private final Duration idleAfter;
    /** Redraws after the filter text settles: a redraw rebuilds every shown line. */
    private final Debouncer filtering;

    // Touched only on the UI thread.
    private final Deque<LogEntry> entries = new ArrayDeque<>();
    private final Map<LogCategory, Integer> counts = new EnumMap<>(LogCategory.class);
    private final Set<LogCategory> shown = EnumSet.of(LogCategory.CHAT, LogCategory.INFO, LogCategory.WARN, LogCategory.ERROR);
    private final GameSession session = new GameSession();
    private ConsoleView view;
    private LogTailer tailer;
    private String filter = "";
    private boolean fileExists;
    private Instant lastModified;
    private boolean revealed;
    /** Whether keys are being sent to the game right now. */
    private boolean typing;
    private List<String> dataPackFiles = List.of();
    private Consumer<ConsoleLine.Link> linkObserver = link -> { };

    @Autowired
    public ConsolePresenter(LogTailer.Factory tailers, GameKeyboard keyboard, MinecraftWorlds worlds, UiExecutor ui,
                            IntelliPProperties properties, @Qualifier(Workers.BACKGROUND) Executor background) {
        this(tailers, keyboard, background, ui,
                Debouncer.delayed(Duration.ofMillis(150), "console-filter"), Clock.systemDefaultZone(),
                properties.console().enabled() ? properties.console().resolvedLogFile(worlds.gameDirectory()) : null,
                properties.console().maxEntries(), properties.console().revealOnSession(), properties.console().idleAfter());
    }

    ConsolePresenter(LogTailer.Factory tailers, UiExecutor ui, Clock clock, Path logFile, int maxEntries,
                     boolean revealOnSession, Duration idleAfter) {
        this(tailers, GameKeyboard.UNSUPPORTED, Runnable::run, ui, Runnable::run, clock, logFile, maxEntries,
                revealOnSession, idleAfter);
    }

    ConsolePresenter(LogTailer.Factory tailers, GameKeyboard keyboard, Executor background, UiExecutor ui,
                     Debouncer filtering, Clock clock, Path logFile, int maxEntries, boolean revealOnSession,
                     Duration idleAfter) {
        this.tailers = tailers;
        this.keyboard = keyboard;
        this.background = background;
        this.ui = ui;
        this.clock = clock;
        this.logFile = logFile;
        this.maxEntries = Math.max(100, maxEntries);
        this.revealOnSession = revealOnSession;
        this.idleAfter = idleAfter;
        this.filtering = filtering;
    }

    /** Binds the view and starts following the log. Must be called on the UI thread. */
    public void attach(ConsoleView view) {
        this.view = view;
        view.setListener(this);
        view.setShownCategories(Set.copyOf(shown));
        render();
        if (logFile == null) {
            view.setSession(ConsoleView.SessionState.NONE, "Turned off (intellip.console.enabled)");
            view.setReloadsEnabled(false, "The console is turned off (intellip.console.enabled)");
            return;
        }
        updateSession();
        tailer = tailers.start(logFile, new LogTailer.Listener() {
            @Override
            public void onNewSession() {
                ui.execute(ConsolePresenter.this::newSession);
            }

            @Override
            public void onEntries(List<LogEntry> batch) {
                ui.execute(() -> add(batch));
            }

            @Override
            public void onFileState(boolean exists, Instant modified) {
                ui.execute(() -> fileState(exists, modified));
            }
        });
    }

    /** Receives the links the user activates; the observer opens their file. */
    public void setLinkObserver(Consumer<ConsoleLine.Link> observer) {
        this.linkObserver = observer;
    }

    /**
     * The files of the open project's data packs changed (paths relative to {@code data/}), so other ids may now be
     * links. Must be called on the UI thread.
     */
    public void setDataPackFiles(Collection<String> files) {
        dataPackFiles = List.copyOf(files);
        if (view != null && !entries.isEmpty()) {
            render();
        }
    }

    private void newSession() {
        entries.clear();
        counts.clear();
        session.reset();
        revealed = false;
        render();
        updateSession();
    }

    private void add(List<LogEntry> batch) {
        for (LogEntry entry : batch) {
            entries.addLast(entry);
            counts.merge(entry.category(), 1, Integer::sum);
            session.accept(entry);
        }
        if (entries.size() > maxEntries) {
            // Drop a tenth more than needed, so the full redraw this takes does not happen on every new entry.
            while (entries.size() > maxEntries - maxEntries / 10) {
                counts.merge(entries.removeFirst().category(), -1, Integer::sum);
            }
            render();
        } else {
            List<ConsoleLine> lines = visible(batch);
            if (!lines.isEmpty()) {
                view.appendLines(lines);
            }
            view.setCounts(Map.copyOf(counts));
        }
        updateSession();
    }

    private void fileState(boolean exists, Instant modified) {
        fileExists = exists;
        lastModified = modified;
        updateSession();
    }

    private void updateSession() {
        if (view == null) {
            return;
        }
        ConsoleView.SessionState state;
        String description;
        if (!fileExists) {
            state = ConsoleView.SessionState.NONE;
            description = "Waiting for Minecraft: no log yet at " + logFile;
        } else if (session.stopped()) {
            state = ConsoleView.SessionState.ENDED;
            description = "Minecraft closed at " + clockTime(lastModified);
        } else if (lastModified != null && lastModified.plus(idleAfter).isBefore(clock.instant())) {
            state = ConsoleView.SessionState.ENDED;
            description = "No output since " + clockTime(lastModified);
        } else {
            state = ConsoleView.SessionState.RUNNING;
            List<String> parts = new ArrayList<>();
            session.world().ifPresent(parts::add);
            session.version().ifPresent(version -> parts.add("Minecraft " + version));
            description = parts.isEmpty() ? "Minecraft is running" : String.join(" · ", parts);
        }
        view.setSession(state, description);
        if (state == ConsoleView.SessionState.RUNNING && revealOnSession && !revealed) {
            revealed = true;
            view.reveal();
        }
        updateReloads(state);
    }

    private void updateReloads(ConsoleView.SessionState state) {
        if (!keyboard.supported()) {
            view.setReloadsEnabled(false, "Only available on Windows for now");
        } else if (state != ConsoleView.SessionState.RUNNING) {
            view.setReloadsEnabled(false, "Minecraft is not running");
        } else if (session.world().isEmpty()) {
            view.setReloadsEnabled(false, "Open a world in Minecraft first");
        } else if (typing) {
            view.setReloadsEnabled(false, "Sending keys to Minecraft…");
        } else {
            view.setReloadsEnabled(true, "");
        }
    }

    @Override
    public void onReloadDataPacks() {
        sendToGame("/reload", options -> List.of(
                new GameKeyboard.Stroke.Press(options.chatKey()), TICK_WAIT,
                new GameKeyboard.Stroke.Type("/reload"), SHORT_WAIT,
                new GameKeyboard.Stroke.Press(ENTER)));
    }

    @Override
    public void onReloadResourcePacks() {
        sendToGame("F3+T", options -> List.of(
                new GameKeyboard.Stroke.Chord(options.debugModifierKey(), options.reloadResourcePacksKey())));
    }

    /**
     * Types into the game on the background executor. Neither the chat nor F3+T works over a screen, and the game often
     * shows one while the user is in the IDE (the pause menu), so open screens are closed first and the pause menu is
     * opened again afterwards.
     */
    private void sendToGame(String action, Function<GameOptions, List<GameKeyboard.Stroke>> script) {
        if (typing || logFile == null || !keyboard.supported()) {
            return;
        }
        typing = true;
        updateSession();
        Path gameDirectory = logFile.toAbsolutePath().getParent().getParent();
        background.execute(() -> {
            String problem;
            try {
                GameOptions options = gameDirectory == null ? GameOptions.DEFAULTS : GameOptions.read(gameDirectory);
                List<GameKeyboard.Stroke> strokes = new ArrayList<>();
                strokes.add(new GameKeyboard.Stroke.LeaveScreens());
                strokes.addAll(script.apply(options));
                strokes.add(TICK_WAIT);
                strokes.add(new GameKeyboard.Stroke.RestorePause());
                problem = keyboard.play(strokes) ? null : "No Minecraft window found to send " + action + " to.";
            } catch (IOException | RuntimeException e) {
                log.warn("Cannot send {} to Minecraft", action, e);
                problem = "Cannot send " + action + " to Minecraft: " + e.getMessage();
            }
            String message = problem;
            ui.execute(() -> {
                typing = false;
                if (message != null) {
                    view.appendLines(List.of(new ConsoleLine(LocalTime.now(clock).format(LOG_TIME),
                            "intelliP", message, LogCategory.WARN, List.of())));
                }
                updateSession();
            });
        });
    }

    private String clockTime(Instant instant) {
        if (instant == null) {
            return "?";
        }
        return LocalTime.ofInstant(instant, clock.getZone()).truncatedTo(ChronoUnit.MINUTES).format(CLOCK_TIME);
    }

    private void render() {
        view.setLines(visible(entries));
        view.setCounts(Map.copyOf(counts));
    }

    private List<ConsoleLine> visible(Collection<LogEntry> source) {
        String needle = filter.toLowerCase(Locale.ROOT);
        List<ConsoleLine> lines = new ArrayList<>();
        for (LogEntry entry : source) {
            if (!shown.contains(entry.category())) {
                continue;
            }
            ConsoleLine line = toLine(entry);
            if (needle.isEmpty() || matches(line, needle)) {
                lines.add(line);
            }
        }
        return lines;
    }

    private static boolean matches(ConsoleLine line, String needle) {
        return line.text().toLowerCase(Locale.ROOT).contains(needle)
                || line.source().toLowerCase(Locale.ROOT).contains(needle)
                || line.time().contains(needle);
    }

    private ConsoleLine toLine(LogEntry entry) {
        StringBuilder text = new StringBuilder(entry.message());
        for (String detail : entry.details()) {
            if (!STACK_FRAME.matcher(detail).find()) {
                text.append('\n').append(detail);
            }
        }
        String source = entry.thread().isEmpty() ? "" : entry.thread() + "/" + entry.level();
        LogCategory category = entry.category();
        List<ConsoleLine.Link> links = new ArrayList<>();
        if (LINKED.contains(category) && !dataPackFiles.isEmpty()) {
            String body = text.toString();
            for (LogReference.Found found : LogReference.find(body)) {
                found.reference().bestMatch(dataPackFiles).ifPresent(path -> links.add(new ConsoleLine.Link(
                        found.start(), found.end(), body.substring(found.start(), found.end()), path, found.reference().line())));
            }
        }
        return new ConsoleLine(entry.time(), source, text.toString(), category, links);
    }

    @Override
    public void onCategoryToggled(LogCategory category, boolean show) {
        if (show ? shown.add(category) : shown.remove(category)) {
            render();
        }
    }

    @Override
    public void onFilterChanged(String text) {
        String normalized = text == null ? "" : text.strip();
        if (!normalized.equals(filter)) {
            filter = normalized;
            filtering.submit(() -> ui.execute(this::render));
        }
    }

    @Override
    public void onClearRequested() {
        entries.clear();
        counts.clear();
        render();
    }

    @Override
    public void onLinkActivated(ConsoleLine.Link link) {
        linkObserver.accept(link);
    }

    @Override
    public void close() {
        if (tailer != null) {
            tailer.close();
        }
    }
}
