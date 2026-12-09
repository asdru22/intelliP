package com.asdrucorp.intellip.presenter;

import java.nio.file.Path;

/**
 * Opens files in the editor, for presenters that show files somewhere else (search results, git changes, vanilla files,
 * translations). {@link EditorNavigator} is the application's; tests pass a lambda. UI thread.
 */
@FunctionalInterface
public interface Navigator {

    /**
     * Opens {@code file} in its tab (a new one if it is not open), reveals it in the project tree and, when it is the
     * active tab then, moves to its 1-based {@code line} (0: wherever the caret was). A file that cannot be opened is
     * reported in the status bar.
     *
     * @param focusEditor whether the editor takes the keyboard
     */
    void open(Path file, int line, boolean focusEditor);

    /** Opens {@code file} and focuses the editor. */
    default void open(Path file) {
        open(file, 0, true);
    }

    /** Opens {@code file} at its 1-based {@code line} and focuses the editor. */
    default void open(Path file, int line) {
        open(file, line, true);
    }
}
