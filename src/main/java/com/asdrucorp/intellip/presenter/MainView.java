package com.asdrucorp.intellip.presenter;

import com.asdrucorp.intellip.settings.Keymap;

import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

/** The main IDE window: chrome around the editor (menus, project tree, editor tabs, status bar). */
public interface MainView {

    interface Listener {
        void onThemeSelected(Theme theme);

        void onExitRequested();

        void onNewProjectRequested();

        void onOpenFolderRequested();

        /** File → Recent Projects → an entry. */
        void onRecentProjectSelected(Path folder);

        void onSaveRequested();

        /** The gear icon in the title bar or File → Settings… was used. */
        void onSettingsRequested();

        /** File > Project Settings... (Ctrl+Alt+Shift+S): the Settings tab's Project page. */
        void onProjectSettingsRequested();

        /** Edit → Find in Files… (Ctrl+Shift+F). */
        void onFindInFilesRequested();

        /** Edit → Go to File… (Ctrl+Shift+N). */
        void onGoToFileRequested();

        /** Edit → Find Usages (Alt+F7): of the objective, tag, storage or macro parameter at the caret. */
        void onFindUsagesRequested();

        /** Tools → New Item…: the files of a new custom item (loot table, model, texture, name). */
        void onNewItemRequested();

        /** Tools → Copy Structures from World…: structures saved in the test world into the data packs. */
        void onCopyStructuresRequested();
    }

    void setListener(Listener listener);

    /** The editor area, one tab per open document. */
    EditorTabsView editors();

    ProjectTreeView projectTree();

    /** The Vanilla Files tool window: the active version's vanilla packs, read-only. */
    VanillaView vanilla();

    /** The Structure tool window: the active file's members and array items. */
    OutlineView outline();

    /** The Minecraft log tool window. */
    ConsoleView console();

    /** The Git tool window. */
    GitView git();

    /** misode, next to or instead of the editor. */
    MisodeView misode();

    /** Blockbench, next to or instead of the editor, for resource pack models. */
    BlockbenchView blockbench();

    /** The translation table of language files, instead of the editor. */
    TranslationView translations();

    /** The structured view of sounds.json files, instead of the editor. */
    SoundsView sounds();

    /** The Settings tab. */
    SettingsView settings();

    /** The Settings tab's Project page. */
    ProjectSettingsView projectSettings();

    /** The updater's Help menu items, offer dialog and progress. */
    UpdateView updates();

    /** The project search window (created on first use). */
    SearchView search();

    /** Asks for a folder to open; blocks until chosen or cancelled. */
    Optional<Path> chooseFolder(String title, Path start);

    /** Shows a warning the user must acknowledge; blocks until closed. */
    void showWarning(String title, String message);

    /** Asks a yes/no question; blocks until answered. */
    boolean confirm(String title, String message, String confirmLabel);

    void focusEditor();

    /** The active document's name, for the window title; null when no document is open. */
    void setDocumentName(String name);

    /** The File → Recent Projects entries, most recent first. */
    void setRecentProjects(List<Path> folders);

    /** The open project's name, or {@code null} for none. */
    void setProjectName(String name);

    /** A new, unopened New Project dialog owned by this window. */
    NewProjectView createNewProjectView();

    /** A new, unopened New Item dialog owned by this window. */
    NewItemView createNewItemView();

    /** A new, unopened Copy Structures from World window owned by this window. */
    StructureCopyView createStructureCopyView();

    void setCaretPosition(int line, int column);

    /** Which grammar drives the editor, e.g. "Minecraft 1.21.10". */
    void setGrammarDescription(String description);

    /** Background task progress; {@code busy=false} hides the progress indicator. */
    void setBackgroundStatus(String message, boolean busy);

    void setProblemCount(int count);

    void applyTheme(Theme theme);

    /** Puts the keymap's shortcuts on the menus and every view's keys. */
    void applyKeymap(Keymap keymap);

    void open();
}
