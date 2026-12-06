package com.asdrucorp.intellip.settings;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * One keyboard shortcut: modifiers and a key. The key is named like the AWT key code without its {@code VK_} prefix
 * ({@code F}, {@code F4}, {@code RIGHT}, {@code OPEN_BRACKET}), so {@link #toString()} ({@code ctrl shift F}) is the
 * text {@code javax.swing.KeyStroke.getKeyStroke(String)} reads, while this class stays free of AWT.
 */
public record Shortcut(boolean ctrl, boolean alt, boolean shift, boolean meta, String key) {

    /** How a few keys are written for people; others are their name in title case ({@code PAGE_UP} → Page Up). */
    private static final Map<String, String> KEY_LABELS = Map.ofEntries(
            Map.entry("SLASH", "/"), Map.entry("BACK_SLASH", "\\"), Map.entry("OPEN_BRACKET", "["),
            Map.entry("CLOSE_BRACKET", "]"), Map.entry("MINUS", "-"), Map.entry("EQUALS", "="),
            Map.entry("PLUS", "+"), Map.entry("COMMA", ","), Map.entry("PERIOD", "."), Map.entry("SEMICOLON", ";"),
            Map.entry("QUOTE", "'"), Map.entry("BACK_QUOTE", "`"), Map.entry("BACK_SPACE", "Backspace"),
            Map.entry("ESCAPE", "Esc"), Map.entry("ENTER", "Enter"),
            Map.entry("ADD", "NumPad +"), Map.entry("SUBTRACT", "NumPad -"));

    public Shortcut {
        if (key == null || key.isBlank() || !key.chars().allMatch(c -> c == '_' || Character.isLetterOrDigit(c))) {
            throw new IllegalArgumentException("Not a key name: " + key);
        }
        key = key.toUpperCase(Locale.ROOT);
    }

    /**
     * Reads {@code ctrl shift F} (the stored form) or {@code Ctrl+Shift+F}; {@code pressed} is ignored. Empty when the
     * text names no key or an unknown modifier.
     */
    public static Optional<Shortcut> parse(String text) {
        if (text == null) {
            return Optional.empty();
        }
        String[] words = text.strip().split("[\\s+]+");
        boolean ctrl = false;
        boolean alt = false;
        boolean shift = false;
        boolean meta = false;
        String key = null;
        for (String word : words) {
            switch (word.toLowerCase(Locale.ROOT)) {
                case "", "pressed" -> {
                }
                case "ctrl", "control" -> ctrl = true;
                case "alt" -> alt = true;
                case "shift" -> shift = true;
                case "meta", "cmd" -> meta = true;
                default -> {
                    if (key != null) {
                        return Optional.empty();
                    }
                    key = word;
                }
            }
        }
        try {
            return key == null ? Optional.empty() : Optional.of(new Shortcut(ctrl, alt, shift, meta, key));
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
    }

    /** {@code Ctrl+Shift+F}, {@code Alt+Right}, {@code Ctrl+/}: how JetBrains writes shortcuts. */
    public String display() {
        List<String> parts = new ArrayList<>();
        if (ctrl) {
            parts.add("Ctrl");
        }
        if (alt) {
            parts.add("Alt");
        }
        if (shift) {
            parts.add("Shift");
        }
        if (meta) {
            parts.add("Meta");
        }
        String label = KEY_LABELS.get(key);
        if (label == null) {
            StringBuilder words = new StringBuilder();
            for (String word : key.split("_")) {
                if (!words.isEmpty()) {
                    words.append(' ');
                }
                words.append(word.charAt(0)).append(word.substring(1).toLowerCase(Locale.ROOT));
            }
            label = words.toString();
        }
        parts.add(label);
        return String.join("+", parts);
    }

    /** The stored form, which {@code KeyStroke.getKeyStroke(String)} also reads: {@code ctrl shift F}. */
    @Override
    public String toString() {
        StringBuilder text = new StringBuilder();
        if (ctrl) {
            text.append("ctrl ");
        }
        if (alt) {
            text.append("alt ");
        }
        if (shift) {
            text.append("shift ");
        }
        if (meta) {
            text.append("meta ");
        }
        return text.append(key).toString();
    }
}
