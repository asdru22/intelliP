package com.asdrucorp.intellip.language.json;

import java.util.ArrayDeque;
import java.util.Collections;
import java.util.Deque;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/**
 * What changed between the schemas of two Minecraft versions: keys an object has now that it did not have in the older
 * version ("since 26.4"), and keys it had then and no longer has. Both schemas are learned from the game itself, so
 * there is no hand-written {@code since} table: a version with no older schema cached simply has no history.
 *
 * <p>Objects are compared position by position: the roots of each kind, then keys, variants, array items and map values
 * present in both. A shape shared by several positions only counts a key as added (or removed) where every position it
 * was compared at agrees.
 */
public final class SchemaHistory {

    public static final SchemaHistory NONE = new SchemaHistory(null, null);

    private final String version;
    private final String previous;
    private final Map<Shape, Set<String>> added = new IdentityHashMap<>();
    private final Map<Shape, Set<String>> removed = new IdentityHashMap<>();

    private SchemaHistory(String version, String previous) {
        this.version = version;
        this.previous = previous;
    }

    /**
     * @param current         the schema in use
     * @param version         its version ({@code 26.4})
     * @param older           the schema of an older version
     * @param previousVersion that version ({@code 26.3})
     */
    public static SchemaHistory compare(JsonSchema current, String version, JsonSchema older, String previousVersion) {
        SchemaHistory history = new SchemaHistory(version, previousVersion);
        if (current.isEmpty() || older.isEmpty()) {
            return history;
        }
        Deque<Shape[]> pending = new ArrayDeque<>();
        current.roots().forEach((kind, shape) -> {
            Shape old = older.root(kind);
            if (old != null) {
                pending.push(new Shape[] {shape, old});
            }
        });
        current.tables().forEach((registry, types) -> types.forEach((type, shape) -> {
            Shape old = older.variant(registry, type);
            if (old != null) {
                pending.push(new Shape[] {shape, old});
            }
        }));
        Set<Pair> seen = new HashSet<>();
        while (!pending.isEmpty()) {
            Shape[] pair = pending.pop();
            if (seen.add(new Pair(pair[0], pair[1]))) {
                history.compare(pair[0], pair[1], pending);
            }
        }
        history.added.values().removeIf(Set::isEmpty);
        history.removed.values().removeIf(Set::isEmpty);
        return history;
    }

    /** Two shapes by identity. */
    private record Pair(Shape current, Shape old) {

        @Override
        public boolean equals(Object other) {
            return other instanceof Pair(Shape c, Shape o) && c == current && o == old;
        }

        @Override
        public int hashCode() {
            return System.identityHashCode(current) * 31 + System.identityHashCode(old);
        }
    }

    private void compare(Shape current, Shape old, Deque<Shape[]> pending) {
        Map<String, Shape> fields = current.fields();
        Map<String, Shape> oldFields = old.fields();
        // only objects with fixed keys on both sides: a map (free names) has nothing to compare
        if (!fields.isEmpty() && !oldFields.isEmpty() && current.any() == null && old.any() == null) {
            Set<String> newKeys = new LinkedHashSet<>(fields.keySet());
            newKeys.removeAll(oldFields.keySet());
            Set<String> goneKeys = new LinkedHashSet<>(oldFields.keySet());
            goneKeys.removeAll(fields.keySet());
            merge(added, current, newKeys);
            merge(removed, current, goneKeys);
        }
        fields.forEach((key, field) -> {
            Shape oldField = oldFields.get(key);
            if (oldField != null) {
                pending.push(new Shape[] {field, oldField});
            }
        });
        current.variants().forEach((key, variant) -> {
            Shape oldVariant = old.variants().get(key);
            if (oldVariant != null) {
                pending.push(new Shape[] {variant, oldVariant});
            }
        });
        if (current.items() != null && old.items() != null) {
            pending.push(new Shape[] {current.items(), old.items()});
        }
        if (current.any() != null && old.any() != null) {
            pending.push(new Shape[] {current.any(), old.any()});
        }
    }

    /** Keys are kept only while every comparison of the shape agrees. */
    private static void merge(Map<Shape, Set<String>> found, Shape shape, Set<String> keys) {
        Set<String> known = found.get(shape);
        if (known == null) {
            found.put(shape, keys);
        } else {
            known.retainAll(keys);
        }
    }

    /** Whether there is an older version to compare with. */
    public boolean isEmpty() {
        return previous == null;
    }

    /** The version in use, or null without history. */
    public String version() {
        return version;
    }

    /** The older version compared with, or null without history. */
    public String previous() {
        return previous;
    }

    /** Whether {@code key} of objects of {@code object} is new since {@link #previous()}. */
    public boolean isAdded(Shape object, String key) {
        return added.getOrDefault(object, Set.of()).contains(key);
    }

    /** Whether objects of {@code object} had {@code key} in {@link #previous()} and no longer have it. */
    public boolean isRemoved(Shape object, String key) {
        return removed.getOrDefault(object, Set.of()).contains(key);
    }

    /** Every key added to {@code object}, for tests. */
    Set<String> added(Shape object) {
        return Collections.unmodifiableSet(added.getOrDefault(object, Set.of()));
    }
}
