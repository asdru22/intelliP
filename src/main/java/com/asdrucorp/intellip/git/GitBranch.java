package com.asdrucorp.intellip.git;

/**
 * A branch of the repository.
 *
 * @param name     short name: {@code main}, or {@code origin/main} for a remote branch
 * @param remote   whether it is a remote-tracking branch
 * @param current  whether it is checked out
 * @param upstream the branch a local branch tracks, or null
 */
public record GitBranch(String name, boolean remote, boolean current, String upstream) {

    /** The name a local branch tracking this remote branch gets: {@code origin/feature/x} → {@code feature/x}. */
    public String localName() {
        if (!remote) {
            return name;
        }
        int slash = name.indexOf('/');
        return slash < 0 ? name : name.substring(slash + 1);
    }
}
