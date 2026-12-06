package com.asdrucorp.intellip.project;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Set;
import java.util.function.Consumer;

/**
 * Watches the folders of a project on disk. Only folders passed to {@link #watch} are reported: a change is
 * reported as the folder whose direct children were created, deleted or renamed.
 */
public interface FileWatcher extends AutoCloseable {

    /** Starts reporting changes to the direct children of {@code directory}. */
    void watch(Path directory);

    @Override
    void close();

    /** Starts a watcher for the project at {@code root}. */
    @FunctionalInterface
    interface Factory {
        /**
         * @param changedDirectories called on a background thread with the watched folders whose children changed,
         *                           batched over a short quiet period
         */
        FileWatcher start(Path root, Consumer<Set<Path>> changedDirectories) throws IOException;
    }
}
