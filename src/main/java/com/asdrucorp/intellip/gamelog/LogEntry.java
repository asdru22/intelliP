package com.asdrucorp.intellip.gamelog;

import java.util.List;
import java.util.regex.Pattern;

/**
 * One message of a game log: a header line such as {@code [03:05:51] [Server thread/ERROR]: Failed to load function
 * poopy:load} plus the lines that follow it without a header of their own (exception messages, stack frames).
 *
 * @param time    the time of day as written, e.g. {@code 03:05:51}; empty for text before the first header
 * @param thread  the logging thread, e.g. {@code Server thread}; empty for text before the first header
 * @param level   the log level
 * @param message the text after the header
 * @param details the following lines without a header, as written
 */
public record LogEntry(String time, String thread, LogLevel level, String message, List<String> details) {

    /** How client chat lines start: {@code [System] [CHAT] } on current versions, {@code [CHAT] } on older ones. */
    private static final Pattern CHAT = Pattern.compile("^(?:\\[[^\\]]*] )?\\[CHAT] ");

    public LogEntry {
        details = List.copyOf(details);
    }

    public LogEntry(String time, String thread, LogLevel level, String message) {
        this(time, thread, level, message, List.of());
    }

    /** Whether this is a line of the in-game chat (tellraw, say, command feedback) as the client logs it. */
    public boolean chat() {
        return CHAT.matcher(message).find();
    }

    public LogCategory category() {
        if (chat()) {
            return LogCategory.CHAT;
        }
        return switch (level) {
            case FATAL, ERROR -> LogCategory.ERROR;
            case WARN -> LogCategory.WARN;
            case INFO -> LogCategory.INFO;
            case DEBUG, TRACE -> LogCategory.DEBUG;
        };
    }
}
