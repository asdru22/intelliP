package com.asdrucorp.intellip.language;

import java.util.Collection;
import java.util.Optional;

/** "Did you mean" suggestions by edit distance. */
public final class Typos {

    private Typos() {
    }

    /**
     * The entry closest to {@code id} by edit distance, if it is close enough to be a typo. A namespace
     * ({@code minecraft:}) is ignored on both sides.
     */
    public static Optional<String> closest(String id, Collection<String> entries) {
        String target = id.substring(id.indexOf(':') + 1);
        int limit = Math.max(1, (target.length() + 2) / 4);
        String best = null;
        int bestDistance = limit + 1;
        for (String entry : entries) {
            String candidate = entry.substring(entry.indexOf(':') + 1);
            if (Math.abs(candidate.length() - target.length()) >= bestDistance) {
                continue;
            }
            int distance = distance(target, candidate, bestDistance);
            if (distance < bestDistance) {
                best = entry;
                bestDistance = distance;
            }
        }
        return Optional.ofNullable(best);
    }

    /** {@code ", did you mean 'x'?"} for the candidate closest to {@code word}, or {@code ""} when none is close. */
    public static String hint(String word, Collection<String> candidates) {
        return hint(word, candidates, ", ");
    }

    /** {@link #hint(String, Collection)} with another separator in front ({@code "; "}). */
    public static String hint(String word, Collection<String> candidates, String separator) {
        return closest(word, candidates).map(best -> separator + "did you mean '" + best + "'?").orElse("");
    }

    /**
     * Edit distance where swapping two neighbouring letters is one typo (optimal string alignment), or something
     * {@code >= limit} once it is known to be at least that.
     */
    private static int distance(String a, String b, int limit) {
        int[] beforePrevious = new int[b.length() + 1];
        int[] previous = new int[b.length() + 1];
        int[] current = new int[b.length() + 1];
        for (int j = 0; j <= b.length(); j++) {
            previous[j] = j;
        }
        for (int i = 1; i <= a.length(); i++) {
            current[0] = i;
            int rowMin = current[0];
            for (int j = 1; j <= b.length(); j++) {
                int cost = a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1;
                current[j] = Math.min(Math.min(current[j - 1] + 1, previous[j] + 1), previous[j - 1] + cost);
                if (i > 1 && j > 1 && a.charAt(i - 1) == b.charAt(j - 2) && a.charAt(i - 2) == b.charAt(j - 1)) {
                    current[j] = Math.min(current[j], beforePrevious[j - 2] + 1);
                }
                rowMin = Math.min(rowMin, current[j]);
            }
            if (rowMin >= limit) {
                return limit;
            }
            int[] recycled = beforePrevious;
            beforePrevious = previous;
            previous = current;
            current = recycled;
        }
        return previous[b.length()];
    }
}
