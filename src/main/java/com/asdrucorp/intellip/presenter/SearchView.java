package com.asdrucorp.intellip.presenter;

import com.asdrucorp.intellip.project.ProjectSearch;

import java.nio.file.Path;
import java.util.List;

/**
 * A passive search window: find text in the project's files (and replace it), or find a file by name. It shows the
 * results it is given and reports what the user types and picks.
 */
public interface SearchView {

    /** What the window searches for; {@code USAGES} shows the mentions of a symbol it was given, with no query. */
    enum Mode { TEXT, FILES, USAGES }

    /**
     * One result row. {@code line} is 1-based, 0 for a file name result. {@code start}/{@code end} delimit the match in
     * {@code text} (the whole line), or are equal when there is nothing to highlight.
     */
    record Result(Path file, String location, int line, String text, int start, int end) {
    }

    interface Listener {
        /** The user typed, toggled an option or switched the mode. */
        void onQueryChanged(Mode mode, ProjectSearch.Query query);

        /** The user asked to replace every match of {@code query} in the project with {@code replacement}. */
        void onReplaceRequested(ProjectSearch.Query query, String replacement);

        /** The user opened a result (double click or Enter). */
        void onResultActivated(Mode mode, Result result);
    }

    void setListener(Listener listener);

    /** Shows the window in {@code mode}, focuses the query and reports it, so earlier text searches again. */
    void show(Mode mode);

    void close();

    /**
     * Shows the window with fixed {@code results} and no query: the usages of a symbol, titled {@code title}. Typing a
     * search switches back to the other modes.
     */
    void showUsages(String title, List<Result> results, String summary);

    /** Replaces the rows; {@code summary} is the line below them ("12 matches in 3 files", or why there are none). */
    void showResults(List<Result> results, String summary);

    /** Asks a yes/no question; blocks until answered. */
    boolean confirm(String title, String message, String confirmLabel);

    void applyTheme(Theme theme);
}
