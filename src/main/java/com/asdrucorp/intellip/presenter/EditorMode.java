package com.asdrucorp.intellip.presenter;

/**
 * How the editor area shows the open file next to one of its other views (misode, Blockbench, the translation table,
 * the structured sounds.json view), like IntelliJ's Markdown editor. Views without a side-by-side layout (translation
 * table, sounds) offer only {@link #TEXT} and {@link #VIEW}.
 */
public enum EditorMode {
    /** The text editor only. */
    TEXT,
    /** The text editor and the other view side by side, synced. */
    SPLIT,
    /** The other view only. */
    VIEW
}
