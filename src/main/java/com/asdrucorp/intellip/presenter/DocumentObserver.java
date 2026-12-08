package com.asdrucorp.intellip.presenter;

import java.nio.file.Path;

/**
 * Follows the editor's active document: which file it is and every change of its text. The presenters that show the
 * active document another way (misode, Blockbench, the translation table, sounds.json, the outline) implement it and
 * are registered with {@link EditorPresenter#addDocumentObserver}. Called on the UI thread.
 */
public interface DocumentObserver {
    /**
     * Another document became active (a file, or null for the sample or when no tab is left, then with an empty text),
     * or the active document's file was renamed or moved.
     */
    void documentOpened(Path file, String text);

    void textChanged(String text);
}
