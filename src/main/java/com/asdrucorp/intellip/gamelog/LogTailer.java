package com.asdrucorp.intellip.gamelog;

import java.nio.file.Path;
import java.time.Instant;
import java.util.List;

/**
 * Follows a game log ({@code <game dir>/logs/latest.log}) as the game writes it, like {@code tail -f}. The game
 * replaces the file each time it starts (the old one is compressed to {@code logs/<date>-<n>.log.gz}); that is reported
 * as a new session.
 */
public interface LogTailer extends AutoCloseable {

    /** Called on the tailer's background thread. */
    interface Listener {
        /** The log was replaced: the game restarted. Entries reported before this belong to the previous session. */
        void onNewSession();

        /** New entries, in order. The first call after starting or after {@link #onNewSession} starts at the top of the file. */
        void onEntries(List<LogEntry> entries);

        /**
         * Whether the log exists, and when it was last written ({@code null} if it does not exist). Reported once at
         * start and whenever either changes.
         */
        void onFileState(boolean exists, Instant lastModified);
    }

    @Override
    void close();

    /** Starts following a log file. */
    @FunctionalInterface
    interface Factory {
        LogTailer start(Path logFile, Listener listener);
    }
}
