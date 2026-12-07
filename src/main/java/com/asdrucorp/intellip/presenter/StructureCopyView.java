package com.asdrucorp.intellip.presenter;

import com.asdrucorp.intellip.project.WorldStructures;

import java.util.List;

/**
 * The passive Copy Structures from World window (Tools → Copy Structures from World…): the structures saved in the
 * project's test world with where each goes and whether it changed, the rules that decide where they go (editable
 * table) and Copy Selected / Copy All. Setters never notify the listener.
 */
public interface StructureCopyView {

    /**
     * One world structure.
     *
     * @param id          its id in the world, {@code namespace:path}
     * @param destination the file it copies to, relative to the project, or empty when no rule takes it
     * @param status      new, changed, up to date or no rule
     * @param copyable    whether it can be copied (a rule takes it)
     */
    record Row(String id, String destination, WorldStructures.Status status, boolean copyable) {
    }

    interface Listener {
        /** The user edited, added, removed or moved a rule; {@code rules} is the whole table. */
        void onRulesChanged(List<WorldStructures.Rule> rules);

        /** Copy the structures with these ids. */
        void onCopyRequested(List<String> ids);

        /** Copy every structure a rule takes that is new or changed. */
        void onCopyAllRequested();

        /** Read the world again. */
        void onRefreshRequested();

        void onCloseRequested();
    }

    void setListener(Listener listener);

    /** Where structures are read from, a line of text (world name and folder, or why there is none). */
    void setSource(String text);

    void setRows(List<Row> rows);

    void setRules(List<WorldStructures.Rule> rules);

    /** The project's data packs, relative to the project, offered in the rules' data pack column. */
    void setPacks(List<String> packs);

    /** A line under the lists: what was done, or the first problem ({@code error}). */
    void setMessage(String message, boolean error);

    /** Shows the window (non-modal) and brings it to front. */
    void open();

    void close();
}
