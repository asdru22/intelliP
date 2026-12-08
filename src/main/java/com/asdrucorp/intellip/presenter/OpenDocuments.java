package com.asdrucorp.intellip.presenter;

import java.nio.file.Path;
import java.util.Optional;

/**
 * The files open as text in editor tabs, for presenters that change files: an open file is read and written through
 * its tab, so unsaved edits are seen and undo works; other files go to disk. Implemented by {@link EditorPresenter}.
 * UI thread.
 */
public interface OpenDocuments {
    /** The text of {@code file}'s tab now, or empty if no tab has it open as text. */
    Optional<String> text(Path file);

    /**
     * Replaces the text of {@code file}'s tab as the smallest edit and saves it. Returns false if no tab has the file
     * open as text.
     */
    boolean replaceText(Path file, String text);
}
