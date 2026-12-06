package com.asdrucorp.intellip.presenter;

import com.asdrucorp.intellip.language.OutlineNode;

import java.util.List;

/**
 * The passive Structure tool window, stacked below the project tree: the active file's members and array items as a
 * tree, the row at the caret marked. A click on a row moves the editor's caret there.
 */
public interface OutlineView {

    interface Listener {
        /**
         * A row was clicked ({@code focusEditor} false: the tree keeps the keyboard) or opened with Enter or a double
         * click (true).
         */
        void onRowChosen(OutlineNode row, boolean focusEditor);

        /** The tool window was shown or hidden; hidden, it is not kept up to date. */
        void onShownChanged(boolean shown);
    }

    void setListener(Listener listener);

    /** Nothing to show, with why. */
    void showEmpty(String message);

    /**
     * The rows of the active file, {@code title} in the header. Rows the user expanded stay expanded when a row with the
     * same labels from the top exists again (the file was edited).
     */
    void showOutline(String title, List<OutlineNode> rows);

    /** Marks the row at the end of {@code path} (rows from the top) as the one at the caret and scrolls to it. */
    void selectPath(List<OutlineNode> path);
}
