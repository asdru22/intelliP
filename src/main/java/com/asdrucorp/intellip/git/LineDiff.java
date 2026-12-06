package com.asdrucorp.intellip.git;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Which lines of a text changed since a base version (the last commit), for the editor's gutter. Myers' diff over
 * lines, after the common start and end are taken off; a difference too large to work out
 * ({@value #MAX_EDITS} edits) marks the whole middle as modified.
 */
public final class LineDiff {

    /** More edits than this and the middle counts as one modified block. */
    static final int MAX_EDITS = 4000;

    private LineDiff() {
    }

    /** The changed blocks of {@code text} against {@code base}, top to bottom. Line ends are {@code \n}. */
    public static List<LineChange> diff(String base, String text) {
        if (base.equals(text)) {
            return List.of();
        }
        if (base.isEmpty()) {
            int lines = (int) text.chars().filter(c -> c == '\n').count() + 1;
            return List.of(new LineChange(0, lines, LineChange.Kind.ADDED));
        }
        if (text.isEmpty()) {
            return List.of(new LineChange(0, 0, LineChange.Kind.DELETED));
        }
        String[] a = base.split("\n", -1);
        String[] b = text.split("\n", -1);
        int start = 0;
        while (start < a.length && start < b.length && a[start].equals(b[start])) {
            start++;
        }
        int endA = a.length;
        int endB = b.length;
        while (endA > start && endB > start && a[endA - 1].equals(b[endB - 1])) {
            endA--;
            endB--;
        }
        List<LineChange> changes = new ArrayList<>();
        boolean[] removed = new boolean[endA - start];
        boolean[] inserted = new boolean[endB - start];
        if (!script(a, start, endA, b, start, endB, removed, inserted)) {
            add(changes, start, endA - start, endB - start);
            return changes;
        }
        // Walk both sides together: every run of removed and inserted lines between equal ones is one block.
        int i = 0;
        int j = 0;
        while (i < removed.length || j < inserted.length) {
            if (i < removed.length && j < inserted.length && !removed[i] && !inserted[j]) {
                i++;
                j++;
                continue;
            }
            int line = start + j;
            int deletions = 0;
            int insertions = 0;
            while (i < removed.length && removed[i]) {
                i++;
                deletions++;
            }
            while (j < inserted.length && inserted[j]) {
                j++;
                insertions++;
            }
            if (deletions == 0 && insertions == 0) {
                break; // the two sides went out of step; never expected
            }
            add(changes, line, deletions, insertions);
        }
        return changes;
    }

    private static void add(List<LineChange> changes, int line, int deletions, int insertions) {
        if (insertions == 0 && deletions == 0) {
            return;
        }
        LineChange.Kind kind = insertions == 0 ? LineChange.Kind.DELETED
                : deletions == 0 ? LineChange.Kind.ADDED : LineChange.Kind.MODIFIED;
        changes.add(new LineChange(line, insertions, kind));
    }

    /**
     * Myers' greedy diff of {@code a[fromA, toA)} and {@code b[fromB, toB)}: marks the lines removed from {@code a} and
     * inserted into {@code b}. Returns false when it takes more than {@link #MAX_EDITS} edits.
     */
    private static boolean script(String[] a, int fromA, int toA, String[] b, int fromB, int toB,
                                  boolean[] removed, boolean[] inserted) {
        int n = toA - fromA;
        int m = toB - fromB;
        if (n == 0 || m == 0) {
            Arrays.fill(removed, true);
            Arrays.fill(inserted, true);
            return true;
        }
        int max = Math.min(n + m, MAX_EDITS);
        int offset = max + 1;
        int[] v = new int[2 * max + 3];
        List<int[]> trace = new ArrayList<>();
        int found = -1;
        for (int d = 0; d <= max && found < 0; d++) {
            trace.add(v.clone());
            for (int k = -d; k <= d; k += 2) {
                int x = k == -d || (k != d && v[offset + k - 1] < v[offset + k + 1])
                        ? v[offset + k + 1] : v[offset + k - 1] + 1;
                int y = x - k;
                while (x < n && y < m && a[fromA + x].equals(b[fromB + y])) {
                    x++;
                    y++;
                }
                v[offset + k] = x;
                if (x >= n && y >= m) {
                    found = d;
                    break;
                }
            }
        }
        if (found < 0) {
            return false;
        }
        // Walk the trace back from the end, marking each step's edit.
        int x = n;
        int y = m;
        for (int d = found; d > 0; d--) {
            int[] previous = trace.get(d);
            int k = x - y;
            boolean down = k == -d || (k != d && previous[offset + k - 1] < previous[offset + k + 1]);
            int prevK = down ? k + 1 : k - 1;
            int prevX = previous[offset + prevK];
            int prevY = prevX - prevK;
            while (x > prevX && y > prevY) {
                x--;
                y--;
            }
            if (down) {
                inserted[prevY] = true;
            } else {
                removed[prevX] = true;
            }
            x = prevX;
            y = prevY;
        }
        return true;
    }
}
