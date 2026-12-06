package com.asdrucorp.intellip.git;

/**
 * Lines of a text that differ from the last commit, as the editor's gutter marks them.
 *
 * @param line  first changed line of the new text, 0-based; for {@link Kind#DELETED} the line the removed ones stood
 *              before (equal to the line count when they were at the end)
 * @param count how many lines of the new text changed; 0 for {@link Kind#DELETED}
 * @param kind  what happened to them
 */
public record LineChange(int line, int count, Kind kind) {

    public enum Kind {
        /** Lines the last commit did not have. */
        ADDED,
        /** Lines that replace others. */
        MODIFIED,
        /** Lines the last commit had, gone here. */
        DELETED
    }
}
