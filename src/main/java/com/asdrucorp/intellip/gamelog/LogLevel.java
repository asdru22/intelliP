package com.asdrucorp.intellip.gamelog;

import java.util.Locale;

/** The log4j level written in a game log line, e.g. the {@code WARN} in {@code [Render thread/WARN]}. */
public enum LogLevel {
    TRACE, DEBUG, INFO, WARN, ERROR, FATAL;

    /** The level named {@code text}, or {@link #INFO} for anything unknown. */
    public static LogLevel parse(String text) {
        try {
            return valueOf(text.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            return INFO;
        }
    }
}
