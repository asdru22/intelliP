package com.asdrucorp.intellip.git;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * The state of a working tree: branch, how far it is from its upstream and the changed files.
 *
 * @param branch   the checked out branch, or null when the head is detached
 * @param head     the short commit id of the head, or null before the first commit
 * @param upstream the branch it tracks ({@code origin/main}), or null
 * @param ahead    commits not pushed yet
 * @param behind   commits of the upstream not pulled yet
 * @param merging  whether a merge is in progress (after a pull with conflicts)
 */
public record GitStatus(String branch, String head, String upstream, int ahead, int behind, List<GitChange> changes,
                        boolean merging) {

    public GitStatus {
        changes = List.copyOf(changes);
    }

    public GitStatus withMerging(boolean merging) {
        return new GitStatus(branch, head, upstream, ahead, behind, changes, merging);
    }

    /** Whether some file has conflicts that must be resolved before committing. */
    public boolean hasConflicts() {
        return changes.stream().anyMatch(change -> change.kind() == GitChange.Kind.CONFLICTED);
    }

    /**
     * Reads the output of {@code git status --porcelain=v2 --branch -z}: NUL-separated entries, the headers first
     * ({@code # branch.head main}), then one entry per file; a rename's entry is followed by its original path.
     */
    public static GitStatus parse(String output) {
        String branch = null;
        String head = null;
        String upstream = null;
        int ahead = 0;
        int behind = 0;
        List<GitChange> changes = new ArrayList<>();
        String[] entries = output.split("\0");
        for (int i = 0; i < entries.length; i++) {
            String entry = entries[i];
            if (entry.isEmpty()) {
                continue;
            }
            if (entry.startsWith("# branch.oid ")) {
                String oid = entry.substring("# branch.oid ".length());
                head = oid.equals("(initial)") ? null : oid.substring(0, Math.min(7, oid.length()));
            } else if (entry.startsWith("# branch.head ")) {
                String name = entry.substring("# branch.head ".length());
                branch = name.equals("(detached)") ? null : name;
            } else if (entry.startsWith("# branch.upstream ")) {
                upstream = entry.substring("# branch.upstream ".length());
            } else if (entry.startsWith("# branch.ab ")) {
                String[] counts = entry.substring("# branch.ab ".length()).split(" ");
                ahead = Math.abs(Integer.parseInt(counts[0]));
                behind = Math.abs(Integer.parseInt(counts[1]));
            } else if (entry.startsWith("1 ")) {
                String[] fields = entry.split(" ", 9);
                changes.add(new GitChange(fields[8], kind(fields[1])));
            } else if (entry.startsWith("2 ")) {
                String[] fields = entry.split(" ", 10);
                String original = i + 1 < entries.length ? entries[++i] : null;
                changes.add(new GitChange(fields[9], GitChange.Kind.RENAMED, original));
            } else if (entry.startsWith("u ")) {
                String[] fields = entry.split(" ", 11);
                changes.add(new GitChange(fields[10], GitChange.Kind.CONFLICTED));
            } else if (entry.startsWith("? ")) {
                changes.add(new GitChange(entry.substring(2), GitChange.Kind.UNTRACKED));
            }
        }
        changes.sort(Comparator.comparing(GitChange::path));
        return new GitStatus(branch, head, upstream, ahead, behind, changes, false);
    }

    /** The kind of an ordinary entry from its {@code XY} field: index then working tree, {@code .} for unchanged. */
    private static GitChange.Kind kind(String xy) {
        if (xy.indexOf('D') >= 0) {
            return GitChange.Kind.DELETED;
        }
        if (xy.indexOf('A') >= 0) {
            return GitChange.Kind.ADDED;
        }
        if (xy.indexOf('R') >= 0 || xy.indexOf('C') >= 0) {
            return GitChange.Kind.RENAMED;
        }
        return GitChange.Kind.MODIFIED;
    }
}
