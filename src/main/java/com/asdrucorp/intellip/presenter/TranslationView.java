package com.asdrucorp.intellip.presenter;

import com.asdrucorp.intellip.language.lang.TranslationTable;

import java.util.Optional;

/**
 * A passive translation table for resource pack language files: every key of a {@code lang/} folder against every
 * language, shown instead of the editor while a language file is open in Table mode. It renders the table it is given,
 * marks missing translations, and reports edits, Ctrl+clicks on missing cells and the mode the user picks.
 */
public interface TranslationView {

    interface Listener {
        void onModeSelected(EditorMode mode);

        /** The user typed {@code value} into the cell of {@code key} and {@code language} (it may have been missing). */
        void onValueEdited(String key, String language, String value);

        /** The user Ctrl+clicked the missing cell of {@code key} and {@code language}. */
        void onMissingActivated(String key, String language);
    }

    void setListener(Listener listener);

    /** Shows or hides the Raw / Table switch; {@code description} names the folder, for its tooltip. */
    void setModeSwitch(boolean visible, String description);

    /**
     * Lays out the editor area and selects {@code mode} in the switch: {@link EditorMode#TEXT} the raw JSON in the
     * editor, {@link EditorMode#VIEW} the table of the whole folder.
     */
    void showMode(EditorMode mode);

    /**
     * Shows {@code table}, keeping the selection and scroll position on the same key and language where they still
     * exist. {@code language} is the open file's, marked in the column headers.
     */
    void showTable(TranslationTable table, String language);

    /** A short line above the table, e.g. that a file has JSON errors; null hides it. */
    void setNotice(String notice);

    /** Asks a yes/no question; blocks until answered. */
    boolean confirm(String title, String message, String confirmLabel);

    /** Asks for a line of text, starting from {@code initial}; empty when cancelled. Blocks until answered. */
    Optional<String> ask(String title, String message, String initial);

    void applyTheme(Theme theme);
}
