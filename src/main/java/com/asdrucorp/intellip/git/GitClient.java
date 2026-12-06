package com.asdrucorp.intellip.git;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

/**
 * What the IDE asks of Git, for the repository whose working tree is {@code root}. Every method blocks (the network
 * ones for long), so callers run them off the UI thread. Failures are {@link IOException}s whose message is Git's own.
 */
public interface GitClient {

    /** Whether Git can be run at all. */
    boolean available();

    /** Whether {@code root} is the top of a working tree (not only inside one). */
    boolean isRepository(Path root);

    void init(Path root) throws IOException;

    GitStatus status(Path root) throws IOException;

    /** Local branches first, then remote-tracking ones, each by name. */
    List<GitBranch> branches(Path root) throws IOException;

    /** The newest {@code max} commits of the head, newest first; empty before the first commit. */
    List<GitCommit> log(Path root, int max) throws IOException;

    /** Tags, the highest version first. */
    List<String> tags(Path root) throws IOException;

    /** The remote pushes go to ({@code origin}, else the first), if there is one. */
    Optional<String> remote(Path root) throws IOException;

    /** The URL of {@link #remote}. */
    Optional<String> remoteUrl(Path root) throws IOException;

    void addRemote(Path root, String name, String url) throws IOException;

    /**
     * Commits {@code paths} (relative to {@code root}) as they are in the working tree, new and deleted files included,
     * and nothing else. During a merge the whole index is committed, as Git refuses partial merge commits.
     */
    void commit(Path root, String message, List<String> paths) throws IOException;

    /** Puts {@code paths} back as the last commit has them. Files the last commit lacks are left alone. */
    void rollback(Path root, List<String> paths) throws IOException;

    /** The changes of one file against the last commit, as a unified diff; a new file shows whole. */
    String diff(Path root, String path) throws IOException;

    /**
     * The text {@code path} (relative to {@code root}) has in the last commit, line ends as {@code \n}; empty when the
     * last commit lacks it, it is binary, or there is no commit yet.
     */
    Optional<String> headText(Path root, String path) throws IOException;

    /** Pushes the current branch; one with no upstream yet is pushed to {@link #remote} and tracks it. */
    void push(Path root) throws IOException;

    /** Pulls the upstream of the current branch, merging when both sides have commits. */
    void pull(Path root) throws IOException;

    void fetch(Path root) throws IOException;

    /** Checks out a branch; a remote one gets a local branch tracking it (or the local one of that name). */
    void switchBranch(Path root, GitBranch branch) throws IOException;

    /** Creates a branch at the head and checks it out. */
    void createBranch(Path root, String name) throws IOException;

    /** Deletes a local branch; refuses one with commits no other branch has. */
    void deleteBranch(Path root, String name) throws IOException;

    /** Creates an annotated tag at the head and pushes it to {@link #remote}. */
    void release(Path root, String tag, String message) throws IOException;

    /** Whether {@code name} is a valid branch or tag name ({@code git check-ref-format}). */
    boolean isValidRefName(String name);
}
