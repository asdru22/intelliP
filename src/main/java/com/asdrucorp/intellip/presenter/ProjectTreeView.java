package com.asdrucorp.intellip.presenter;

import com.asdrucorp.intellip.git.GitChange;
import com.asdrucorp.intellip.project.FileEntry;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The passive project tree (the explorer sidebar). Folders load lazily: the view shows a folder's children only
 * after the presenter pushed them with {@link #setChildren}, and asks for them with {@link Listener#onExpanded}.
 *
 * <p>The tree is split into {@linkplain Section sections}, one visible at a time: either the whole project, or one
 * per pack (data pack, resource pack) with tabs to switch between them. A section's root folder is not shown as a
 * row; its children are the top level.
 */
public interface ProjectTreeView {

    /**
     * @param root        the folder whose children are the top level of this section
     * @param label       the tab title, e.g. "datapack"
     * @param description the tab tooltip, e.g. "Data pack"
     */
    record Section(Path root, String label, String description) {
    }

    interface Listener {
        void onOpenFolderRequested();

        /** A folder whose children were never pushed was expanded. */
        void onExpanded(Path directory);

        /** A file was clicked or Enter was pressed on it. */
        void onOpenRequested(Path file);

        /** @param selected the selected file or folder, or {@code null} for the project root */
        void onNewFileRequested(Path selected);

        /** @param selected the selected file or folder, or {@code null} for the project root */
        void onNewFolderRequested(Path selected);

        /** Asked while the user types a new name: the problem to show, or {@code null}. */
        String validateNewName(Path parent, String name, boolean folder);

        /**
         * Asked while the user types a new file name: the extension that will be added to it (shown greyed after the
         * name, e.g. {@code .mcfunction} inside a function folder), or {@code ""}.
         */
        String newFileExtension(Path parent, String name);

        /** @param name what the user typed; the presenter adds the {@linkplain #newFileExtension extension} */
        void onCreateCommitted(Path parent, String name, boolean folder);

        void onRenameRequested(Path path);

        /** Asked while the user types a new name: the problem to show, or {@code null}. */
        String validateRename(Path path, String newName);

        void onRenameCommitted(Path path, String newName);

        void onDeleteRequested(List<Path> paths);

        /** Entries of this tree were dragged onto {@code targetDirectory}. */
        void onMoveRequested(List<Path> sources, Path targetDirectory);

        /** Undo the last move or rename made in the tree. */
        void onUndoRequested();

        /** Redo the last undone move or rename. */
        void onRedoRequested();

        /** Files were dropped from outside the IDE, or dragged with the copy modifier. */
        void onCopyRequested(List<Path> sources, Path targetDirectory);

        void onCopyPathRequested(List<Path> paths, boolean relative);

        void onRevealRequested(Path path);

        void onRefreshRequested();

        /** A section tab was clicked. */
        void onSectionSelected(Path root);

        /** The "one tab per pack" option was switched. */
        void onPackTabsToggled(boolean enabled);
    }

    void setListener(Listener listener);

    /** No folder is open. */
    void showEmpty();

    /** A new project folder: shows {@code name} as the sidebar title and clears every section. */
    void setRoot(Path root, String name);

    /**
     * Replaces the sections. A section whose root was already shown keeps its tree (expansion, selection); new ones
     * start unloaded. Tabs are shown only for more than one section.
     */
    void setSections(List<Section> sections);

    /** Makes the section rooted at {@code root} the visible one. */
    void showSection(Path root);

    /** The state of the "one tab per pack" option; {@code available} is false when the project has fewer than two packs. */
    void setPackTabs(boolean enabled, boolean available);

    /**
     * The current children of a folder, in display order. Entries that are still there keep their expansion and
     * selection. Ignored if {@code directory} is not in the tree.
     */
    void setChildren(Path directory, List<FileEntry> children);

    /** Shows an inline name field for a new entry inside {@code parent}. */
    void startCreate(Path parent, boolean folder);

    /** Shows an inline name field over {@code path}. */
    void startRename(Path path);

    /** Expands the folders above {@code path} in the visible section, selects it and scrolls to it. */
    void reveal(Path path);

    /** Asks a yes/no question; blocks until answered. */
    boolean confirm(String title, String message, String confirmLabel);

    void showError(String message);

    void copyToClipboard(String text);

    /** How far each level of the tree is indented, in pixels (scaled by the view on HiDPI screens). */
    void setTreeIndent(int treeIndent);

    /**
     * The folder names the active Minecraft version reads right below {@code data/<namespace>/}
     * ({@code DataPackLayout.topFolders}); other folders there are shown as likely typos.
     */
    void setDataFolders(Set<String> folders);

    /**
     * Files with uncommitted changes and the folders holding them (as {@link GitChange.Kind#MODIFIED}, or
     * {@link GitChange.Kind#CONFLICTED} when a file inside has conflicts), by absolute path; their names are colored
     * like JetBrains IDEs do. Replaces the previous map; empty when the project is no Git repository.
     */
    void setFileStatuses(Map<Path, GitChange.Kind> statuses);
}
