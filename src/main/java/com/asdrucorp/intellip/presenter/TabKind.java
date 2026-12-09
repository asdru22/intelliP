package com.asdrucorp.intellip.presenter;

import java.io.IOException;
import java.nio.file.Path;

/**
 * A kind of editor tab other than text, like IntelliJ's {@code FileEditorProvider}: which files it opens and how. The
 * IDE's kinds are beans ({@link ImageTabKind}, {@link SoundTabKind}, {@link StructureTabKind}) that
 * {@link EditorPresenter} receives as a list; the first that accepts a file opens it, and a file no kind accepts opens
 * as text. A new kind of tab is a new bean, plus its view in {@code EditorTabsPanel}; each kind carries its own
 * dependencies. UI thread.
 */
public interface TabKind {

    /** Whether {@code file} opens in a tab of this kind (by its name: the file may not be read yet). */
    boolean accepts(Path file);

    /**
     * Adds a tab for {@code file} at {@code index} of {@code tabs} (not selected) and opens the file in it. On failure
     * the tab is closed again ({@link #failed}).
     *
     * @param readOnly the file may be looked at but not changed (a vanilla file)
     * @throws IOException if the file cannot be shown; no tab stays
     */
    OpenedTab open(EditorTabsView tabs, int index, Path file, boolean readOnly) throws IOException;

    /** A file or folder was renamed or moved in the IDE, whether open or not (images move their sidecars along). */
    default void fileMoved(Path from, Path to) {
    }

    /** Closes the tab of a file that could not be opened and gives the reason as an {@link IOException}. */
    static IOException failed(EditorTabsView tabs, TabView tab, Exception e) {
        tabs.closeTab(tab);
        return e instanceof IOException io ? io : new IOException(e.getMessage(), e);
    }

    /** The name a tab shows for {@code file}. */
    static String nameOf(Path file) {
        Path name = file.getFileName();
        return name == null ? file.toString() : name.toString();
    }
}
