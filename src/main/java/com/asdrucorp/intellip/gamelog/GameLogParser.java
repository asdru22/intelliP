package com.asdrucorp.intellip.gamelog;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Turns the lines of a game log into {@link LogEntry entries}. Lines without a header (exception messages, stack
 * frames) belong to the entry before them, so the last entry stays pending until the next header arrives or
 * {@link #flush} is called. Not thread-safe: one parser per log.
 *
 * <p>Understands the vanilla pattern {@code [HH:mm:ss] [thread/LEVEL]: message} and the variants of mod loaders that
 * add a logger name ({@code [HH:mm:ss] [thread/LEVEL] [logger]: message}) or milliseconds.
 */
public final class GameLogParser {

    private static final Pattern HEADER = Pattern.compile(
            "^\\[(\\d{1,2}:\\d{2}:\\d{2})(?:[.,]\\d+)?] \\[([^\\]]*)/([A-Z]+)](?: \\[[^\\]]*])?:? ?(.*)$");

    private String time;
    private String thread;
    private LogLevel level;
    private String message;
    private final List<String> details = new ArrayList<>();

    /** Parses one line (no line terminator). Returns the entry it completed, if any. */
    public Optional<LogEntry> feed(String line) {
        Matcher header = HEADER.matcher(line);
        if (!header.matches()) {
            if (message == null) {
                // Text before the first header (or a log that is not log4j's): an entry of its own.
                return line.isBlank() ? Optional.empty() : Optional.of(new LogEntry("", "", LogLevel.INFO, line));
            }
            details.add(line);
            return Optional.empty();
        }
        Optional<LogEntry> done = flush();
        time = header.group(1);
        thread = header.group(2);
        level = LogLevel.parse(header.group(3));
        message = header.group(4);
        return done;
    }

    /** Parses several lines; returns the entries they completed. */
    public List<LogEntry> feed(List<String> lines) {
        List<LogEntry> done = new ArrayList<>();
        for (String line : lines) {
            feed(line).ifPresent(done::add);
        }
        return done;
    }

    /** Completes the pending entry, if there is one. */
    public Optional<LogEntry> flush() {
        if (message == null) {
            return Optional.empty();
        }
        // Trailing blank lines are separators, not part of the message.
        int end = details.size();
        while (end > 0 && details.get(end - 1).isBlank()) {
            end--;
        }
        LogEntry entry = new LogEntry(time, thread, level, message, details.subList(0, end));
        message = null;
        details.clear();
        return Optional.of(entry);
    }

    /** Forgets the pending entry, for example when the log was replaced. */
    public void reset() {
        message = null;
        details.clear();
    }
}
