package com.asdrucorp.intellip.presenter;

import com.asdrucorp.intellip.minecraft.VanillaFiles;

import java.util.List;

/**
 * The passive Vanilla Files tool window: a read-only tree of the active Minecraft version's vanilla packs
 * ({@code data/} of the server jar, {@code assets/} of the client jar). Folders load lazily: the view shows a folder's
 * children only after the presenter pushed them with {@link #setChildren}, and asks for them with
 * {@link Listener#onExpanded}. A filter replaces the tree with a flat list of matching files.
 */
public interface VanillaView {

    interface Listener {
        /** A folder whose children were never pushed was expanded ({@code "data/minecraft"}). */
        void onExpanded(String folder);

        /** A file was clicked or Enter was pressed on it ({@code "data/minecraft/recipe/stick.json"}). */
        void onOpenRequested(String path);

        /** The filter text changed; blank shows the tree again. */
        void onFilterChanged(String query);
    }

    void setListener(Listener listener);

    /** Nothing to browse, with why. */
    void showEmpty(String message);

    /** A new tree: {@code title} in the header ("Minecraft 26.3"), every folder collapsed and unloaded. */
    void setVersion(String title, String tooltip);

    /** The children of {@code folder} ({@code ""} for the top level), in display order. */
    void setChildren(String folder, List<VanillaFiles.Entry> children);

    /** Shows the tree (the filter is blank). */
    void showTree();

    /** Shows the files matching the filter instead of the tree, with a line saying how many. */
    void showResults(List<VanillaFiles.Entry> results, String summary);
}
