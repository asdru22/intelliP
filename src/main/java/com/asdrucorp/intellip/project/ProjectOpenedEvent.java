package com.asdrucorp.intellip.project;

import java.nio.file.Path;

/**
 * A project folder was opened ({@link Workspace#open}), replacing the one open before. Published on the thread that
 * opened it (the UI thread), after {@link Workspace#root()} already answers {@code root}; its packs are not scanned yet.
 *
 * @param root the project folder, absolute and normalized
 */
public record ProjectOpenedEvent(Path root) {
}
