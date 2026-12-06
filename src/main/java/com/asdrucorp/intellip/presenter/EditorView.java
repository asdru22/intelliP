package com.asdrucorp.intellip.presenter;

import com.asdrucorp.intellip.git.LineChange;
import com.asdrucorp.intellip.language.Breadcrumb;
import com.asdrucorp.intellip.language.Diagnostic;
import com.asdrucorp.intellip.language.DocumentLink;
import com.asdrucorp.intellip.language.LanguageSupport;

import java.util.List;
import java.util.Optional;
import java.util.function.Function;

/** A passive code editor. */
public interface EditorView extends TabView {

    interface Listener {
        /** The document changed. Called on the UI thread with the full new text. */
        void onTextChanged(String text);

        /** The caret moved. {@code line} and {@code column} are 1-based. */
        void onCaretMoved(int line, int column);

        /** The user Ctrl+clicked a link the language support reported ({@link LanguageSupport#linkAt}). */
        void onLinkActivated(DocumentLink link);

        /**
         * Tab was pressed with the caret at {@code caret} and nothing selected. Return true when the presenter used it
         * (the view then inserts no tab); false leaves Tab to the editor.
         */
        boolean onTabPressed(String text, int caret);

        /** Whether Extract Function applies to this editor's file (the context menu greys it out otherwise). */
        default boolean canExtractFunction() {
            return false;
        }

        /** The user asked to extract the lines {@code [selectionStart, selectionEnd)} touch into a new function. */
        default void onExtractFunction(int selectionStart, int selectionEnd) {
        }

        /** Whether Reformat File applies to this editor's file (JSON; the context menu greys it out otherwise). */
        default boolean canReformat() {
            return false;
        }

        /** The user asked to reformat the whole file. */
        default void onReformat() {
        }
    }

    /** What Extract Function writes: the new function's folder ({@code my_pack:util}) and name, and its commands. */
    record Extraction(String folder, String name, String commands) {
    }

    /** What the extraction dialog shows under its fields: the problem (null when none) and the file it creates. */
    record ExtractionCheck(String problem, String file) {
    }

    /**
     * Shows the Extract Function dialog filled in with {@code proposal}, re-checking every edit with {@code check}.
     * Answers what the user confirmed, or empty when cancelled.
     */
    default Optional<Extraction> askExtraction(Extraction proposal, Function<Extraction, ExtractionCheck> check) {
        return Optional.empty();
    }

    void setListener(Listener listener);

    void setText(String text);

    /**
     * Replaces {@code [start, end)} of the text with {@code replacement} as one undoable edit, keeping the caret where
     * it can stay. Reported through {@link Listener#onTextChanged} like typing.
     */
    void replaceRange(int start, int end, String replacement);

    /**
     * What Tab would do for the text in {@code [start, end)}: the editor shows the word as a suggestion (dimmed, italic
     * when {@code ghost}) and the message above it.
     */
    record Hint(int start, int end, String message, boolean ghost) {
    }

    /** Shows the Tab hint, or removes it when {@code hint} is null. */
    void showHint(Hint hint);

    /** Puts the caret at a document offset; out-of-range offsets are clamped. */
    void setCaret(int offset);

    /** Selects {@code [start, end)}, the caret at {@code end}, scrolled into view. */
    default void select(int start, int end) {
        setCaret(end);
    }

    /** Language port used synchronously for highlighting and completion. */
    void setLanguageSupport(LanguageSupport languageSupport);

    /** Replaces the problems shown as squiggles and error-strip marks. */
    void showDiagnostics(List<Diagnostic> diagnostics);

    /**
     * Replaces the path from the top of the document to the caret shown under the editor ({@code pools[0] › entries[2]});
     * empty hides the bar. Clicking a step moves the caret there.
     */
    default void showBreadcrumbs(List<Breadcrumb> path) {
    }

    /** Replaces the lines marked in the gutter as changed since the last commit; empty for none. */
    void showLineChanges(List<LineChange> changes);

    /** Moves the caret to the start of a 1-based line and scrolls it into view; out-of-range lines are clamped. */
    void goToLine(int line);

    /** Wraps long lines at the editor's width instead of scrolling sideways. */
    void setWordWrap(boolean wordWrap);

    /** Takes no typing, pasting or other edits while {@code readOnly}; reading, selecting and links still work. */
    default void setReadOnly(boolean readOnly) {
    }
}
