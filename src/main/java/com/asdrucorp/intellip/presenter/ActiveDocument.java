package com.asdrucorp.intellip.presenter;

/**
 * The text of the editor's active tab, for presenters that mirror it in a page (misode, Blockbench). Implemented by
 * {@link EditorPresenter}. UI thread.
 */
public interface ActiveDocument {
    /** The active tab's text; empty when no text tab is active. */
    String text();

    /** Replaces the whole text, applied as the smallest edit so caret and undo survive. */
    void replaceText(String text);
}
