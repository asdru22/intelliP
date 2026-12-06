package com.asdrucorp.intellip.git;

/**
 * One changed file of the working tree, as {@code git status} reports it.
 *
 * @param path         path relative to the repository root, with {@code /} separators
 * @param kind         what happened to it
 * @param originalPath the path before a rename, or null
 */
public record GitChange(String path, Kind kind, String originalPath) {

    public enum Kind {
        MODIFIED, ADDED, DELETED, RENAMED, UNTRACKED, CONFLICTED
    }

    public GitChange(String path, Kind kind) {
        this(path, kind, null);
    }

    /** The file name, without its folder. */
    public String name() {
        int slash = path.lastIndexOf('/');
        return slash < 0 ? path : path.substring(slash + 1);
    }

    /** The folder the file is in, relative to the repository root; empty for files at the root. */
    public String folder() {
        int slash = path.lastIndexOf('/');
        return slash < 0 ? "" : path.substring(0, slash);
    }
}
