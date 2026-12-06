package com.asdrucorp.intellip.settings;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * The keyboard shortcuts of every {@link KeyAction}: its defaults, unless the user changed them. Immutable; only the
 * changes are kept (and stored), so new defaults of a later version reach actions the user never touched.
 */
public final class Keymap {

    public static final Keymap DEFAULT = new Keymap(Map.of());

    private final Map<KeyAction, List<Shortcut>> overrides;

    private Keymap(Map<KeyAction, List<Shortcut>> overrides) {
        EnumMap<KeyAction, List<Shortcut>> copy = new EnumMap<>(KeyAction.class);
        overrides.forEach((action, shortcuts) -> {
            if (!shortcuts.equals(action.defaults())) {
                copy.put(action, List.copyOf(shortcuts));
            }
        });
        this.overrides = Collections.unmodifiableMap(copy);
    }

    /** A keymap with these changes from the defaults; entries equal to the defaults are dropped. */
    public static Keymap of(Map<KeyAction, List<Shortcut>> overrides) {
        return overrides.isEmpty() ? DEFAULT : new Keymap(overrides);
    }

    public List<Shortcut> shortcuts(KeyAction action) {
        return overrides.getOrDefault(action, action.defaults());
    }

    public boolean isModified(KeyAction action) {
        return overrides.containsKey(action);
    }

    /** The actions whose shortcuts differ from the defaults, with their shortcuts (empty: none at all). */
    public Map<KeyAction, List<Shortcut>> overrides() {
        return overrides;
    }

    /** This keymap with {@code action} on exactly {@code shortcuts}. */
    public Keymap with(KeyAction action, List<Shortcut> shortcuts) {
        EnumMap<KeyAction, List<Shortcut>> changed = new EnumMap<>(KeyAction.class);
        changed.putAll(overrides);
        changed.put(action, List.copyOf(shortcuts));
        return new Keymap(changed);
    }

    /** This keymap with {@code shortcut} added to {@code action}'s (no change if it has it already). */
    public Keymap adding(KeyAction action, Shortcut shortcut) {
        List<Shortcut> current = shortcuts(action);
        if (current.contains(shortcut)) {
            return this;
        }
        List<Shortcut> added = new ArrayList<>(current);
        added.add(shortcut);
        return with(action, added);
    }

    /** This keymap with {@code shortcut} taken off every action other than {@code keep} it would conflict with. */
    public Keymap removingConflicts(KeyAction keep, Shortcut shortcut) {
        Keymap result = this;
        for (KeyAction other : conflicts(keep, shortcut)) {
            List<Shortcut> remaining = new ArrayList<>(result.shortcuts(other));
            remaining.remove(shortcut);
            result = result.with(other, remaining);
        }
        return result;
    }

    /** This keymap with {@code action} back on its defaults. */
    public Keymap reset(KeyAction action) {
        if (!isModified(action)) {
            return this;
        }
        EnumMap<KeyAction, List<Shortcut>> changed = new EnumMap<>(KeyAction.class);
        changed.putAll(overrides);
        changed.remove(action);
        return of(changed);
    }

    /** The other actions that {@code shortcut} would be ambiguous with if {@code action} had it too. */
    public List<KeyAction> conflicts(KeyAction action, Shortcut shortcut) {
        List<KeyAction> found = new ArrayList<>();
        for (KeyAction other : KeyAction.values()) {
            if (other != action && action.overlaps(other) && shortcuts(other).contains(shortcut)) {
                found.add(other);
            }
        }
        return found;
    }

    /** The other actions that share one of {@code action}'s shortcuts where both are read. */
    public List<KeyAction> conflicts(KeyAction action) {
        List<KeyAction> found = new ArrayList<>();
        for (Shortcut shortcut : shortcuts(action)) {
            for (KeyAction other : conflicts(action, shortcut)) {
                if (!found.contains(other)) {
                    found.add(other);
                }
            }
        }
        return found;
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof Keymap other && overrides.equals(other.overrides);
    }

    @Override
    public int hashCode() {
        return overrides.hashCode();
    }

    @Override
    public String toString() {
        return "Keymap" + overrides;
    }
}
