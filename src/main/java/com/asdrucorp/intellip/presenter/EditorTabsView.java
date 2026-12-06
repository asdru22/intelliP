package com.asdrucorp.intellip.presenter;

/**
 * The passive editor area: one tab per open document, each with its own content: an {@link EditorView} for text, a
 * {@link PixelEditorView} for images. It shows the tabs it is told about, in the order given, and reports which tab the
 * user picks or closes. Programmatic changes ({@link #selectTab}, {@link #closeTab}) are not reported back.
 */
public interface EditorTabsView {

    interface Listener {
        /** The user picked {@code tab}. */
        void onTabSelected(TabView tab);

        /** The user asked to close {@code tab} (close button, middle click, Ctrl+F4, menu). */
        void onTabCloseRequested(TabView tab);

        /** The user asked to close every tab but {@code tab}. */
        void onCloseOthersRequested(TabView tab);

        void onCloseAllRequested();

        /** The user dragged {@code tab} to {@code index} (0 = first); the view already shows it there. */
        void onTabMoved(TabView tab, int index);

        /** The user asked for a new file from the tab menu of {@code tab}. */
        void onNewFileRequested(TabView tab);
    }

    void setListener(Listener listener);

    /**
     * Adds a tab with a new, empty editor at {@code index} (0 = first) and returns that editor. The tab is not
     * selected.
     *
     * @param name    the file name, shown as the tab's title (its extension picks the icon)
     * @param tooltip shown when hovering the tab, e.g. the file's full path; null for none
     */
    EditorView addTab(int index, String name, String tooltip);

    /** Like {@link #addTab}, with a new, empty pixel editor. */
    PixelEditorView addImageTab(int index, String name, String tooltip);

    /** Like {@link #addTab}, with a new, empty sound player. */
    SoundView addSoundTab(int index, String name, String tooltip);

    /** Like {@link #addTab}, with a new, empty structure preview. */
    StructureView addStructureTab(int index, String name, String tooltip);

    /** Updates a tab after its file was renamed, moved or deleted ({@code deleted} marks the title). */
    void setTab(TabView tab, String name, String tooltip, boolean deleted);

    /** Shows {@code tab} and its content. */
    void selectTab(TabView tab);

    /** Removes {@code tab}; with no tabs left the area shows that no file is open. */
    void closeTab(TabView tab);
}
