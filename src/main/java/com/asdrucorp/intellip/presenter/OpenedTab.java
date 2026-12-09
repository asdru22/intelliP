package com.asdrucorp.intellip.presenter;

import java.io.IOException;
import java.nio.file.Path;

/**
 * One open tab of a {@link TabKind}: its view and what {@link EditorPresenter} asks of it to save, reload and close it.
 * Tabs of other kinds than text have no text: the editor's text methods treat them as if no text were open. UI thread.
 */
public interface OpenedTab {

    /** The content the tab shows. */
    TabView view();

    /** Whether the content differs from the file. */
    boolean edited();

    /** Writes the content to {@code target}; returns false for content that is never edited, which writes nothing. */
    default boolean write(Path target) throws IOException {
        return false;
    }

    /** Reads the file again if it changed on disk and the tab has no edits (the tab shows again). */
    default void reloadIfChanged(Path file) throws IOException {
    }

    /** Reads the file again after something else rewrote it (a git checkout); the tab has no edits. */
    default void reloadFromDisk(Path file) throws IOException {
        reloadIfChanged(file);
    }

    /**
     * The tab's file was renamed or moved to {@code file}, or deleted ({@code deleted}; its content stays in the tab), or
     * is back after a deletion.
     */
    default void fileChanged(Path file, boolean deleted) {
    }

    /** The tab closed: stops what it still runs (playing, loading). */
    default void dispose() {
    }
}
