package com.asdrucorp.intellip.presenter;

import com.asdrucorp.intellip.settings.KeyAction;
import com.asdrucorp.intellip.settings.Shortcut;

import java.util.List;

/**
 * The passive Settings tab, opened from the gear icon in the title bar. It shows the values it is told and reports each
 * change the user makes; it applies nothing itself.
 */
public interface SettingsView {

    /** What the Settings tab shows. {@code treeIndent} is in pixels. */
    record Values(Theme theme, int treeIndent, boolean wordWrap, boolean misodeMirror) {

        public Values(Theme theme, int treeIndent, boolean wordWrap) {
            this(theme, treeIndent, wordWrap, true);
        }
    }

    /** The Settings tab's pages, listed at its left like JetBrains' settings. */
    enum Page {
        GENERAL("Appearance & Editor"), KEYMAP("Keymap"), PROJECT("Project");

        private final String label;

        Page(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    /**
     * One action of the keymap page.
     *
     * @param scope     where its keys work ("Main menu", "Editor" …)
     * @param shortcuts its shortcuts as people read them ({@code Ctrl+Shift+F}); empty for none
     * @param modified  whether they differ from the defaults
     * @param conflicts the actions that share one of them where both work, by name
     */
    record KeymapRow(KeyAction action, String scope, String name, List<String> shortcuts, boolean modified,
                     List<String> conflicts) {

        public KeymapRow {
            shortcuts = List.copyOf(shortcuts);
            conflicts = List.copyOf(conflicts);
        }
    }

    interface Listener {
        void onThemeChanged(Theme theme);

        void onTreeIndentChanged(int treeIndent);

        void onWordWrapChanged(boolean wordWrap);

        void onMisodeMirrorChanged(boolean misodeMirror);

        /** The user asked to put every setting of the first page back to its default. */
        void onResetRequested();

        /** The names of the actions {@code shortcut} would be ambiguous with if {@code action} had it too. */
        List<String> onShortcutProbed(KeyAction action, Shortcut shortcut);

        /**
         * {@code shortcut} was added to {@code action}; with {@code removeConflicts} it is taken off the actions it
         * would be ambiguous with.
         */
        void onShortcutAdded(KeyAction action, Shortcut shortcut, boolean removeConflicts);

        /** Every shortcut of {@code action} was removed. */
        void onShortcutsRemoved(KeyAction action);

        /** {@code action} went back to its default shortcuts. */
        void onShortcutReset(KeyAction action);

        /** Every action went back to its default shortcuts. */
        void onKeymapReset();
    }

    void setListener(Listener listener);

    /** Fills the controls. Not reported back through the listener. */
    void showValues(Values values);

    /** Fills the keymap page, in {@link KeyAction} order. Not reported back through the listener. */
    void showKeymap(List<KeymapRow> rows);

    /** The range the tree indent control allows. */
    void setTreeIndentRange(int min, int max);

    /** Opens the Settings tab on {@code page}, or selects it if it is open. */
    void open(Page page);
}
