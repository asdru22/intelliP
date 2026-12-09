package com.asdrucorp.intellip.presenter;

import com.asdrucorp.intellip.language.DataPackLayout;
import com.asdrucorp.intellip.language.LanguageSupport;

import java.nio.file.Path;

/**
 * A text tab of {@link EditorPresenter}, as the editor actions ({@link ReformatAction}, {@link ExtractFunctionAction},
 * {@link FunctionWordExpander}, {@link BreadcrumbsUpdater}) see it: its file, text, language and caret, and its view to
 * change. UI thread, except where an action says otherwise.
 */
interface TextTab {

    /** The file, or null for the sample. */
    Path file();

    String text();

    /** The language of the file; null before the presenter is attached. */
    LanguageSupport language();

    /** Where data packs of the language's version keep each kind of resource. */
    DataPackLayout layout();

    /** The caret's 1-based line and column. */
    int line();

    int column();

    /** A file the user may look at but not change (a vanilla file). */
    boolean readOnly();

    EditorView view();

    /** The caret's offset in {@link #text}, or -1 when its line is not there (any more). */
    default int caretOffset() {
        return offsetOf(text(), line(), column());
    }

    /** The offset of a 1-based line and column in {@code text}, clamped to the line's end; -1 when there is no such line. */
    static int offsetOf(String text, int line, int column) {
        int offset = 0;
        for (int i = 1; i < line; i++) {
            int newline = text.indexOf('\n', offset);
            if (newline < 0) {
                return -1;
            }
            offset = newline + 1;
        }
        int lineEnd = text.indexOf('\n', offset);
        return Math.min(offset + Math.max(0, column - 1), lineEnd < 0 ? text.length() : lineEnd);
    }
}
