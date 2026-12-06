package com.asdrucorp.intellip.language.snbt;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Where the end of unfinished SNBT is (<code>{text:"a", click_event:{action:"ru</code>): the compounds and lists still open
 * around it, outermost first, and the word being typed. Completion reads text up to the caret only, so unclosed brackets
 * and strings are expected; a typed array ({@code [I;…]}) or an unclosed {@code (…)} leaves nothing to complete.
 *
 * @param frames     the open compounds and lists, outermost first; empty outside any
 * @param tokenStart where the word being typed starts, or the text's length when none is
 * @param token      the word being typed, unquoted; null when none is
 * @param quote      the quote the word started with ({@code "} or {@code '}), or 0 when it is bare or there is none
 */
public record SnbtCursor(List<Frame> frames, int tokenStart, String token, char quote) {

    /** Nothing to complete. */
    public static final SnbtCursor NONE = new SnbtCursor(List.of(), 0, null, (char) 0);

    /** One open compound or list. */
    public static final class Frame {

        private final boolean compound;
        private final String keyIn;
        private final int start;
        private final Set<String> keys = new LinkedHashSet<>();
        private final Map<String, String> values = new HashMap<>();
        private String key;
        private boolean afterColon;

        Frame(boolean compound, String keyIn, int start) {
            this.compound = compound;
            this.keyIn = keyIn;
            this.start = start;
        }

        /** Where its opening bracket is in the text read. */
        public int start() {
            return start;
        }

        /** Whether this is a compound ({@code {}); else a list. */
        public boolean compound() {
            return compound;
        }

        /** The key of the enclosing compound this is the value of; null for an element of a list and for the outermost. */
        public String keyIn() {
            return keyIn;
        }

        /** The keys written so far (a compound only). */
        public Set<String> keys() {
            return keys;
        }

        /** The words written as values of keys so far ({@code id}, {@code action}), unquoted: for picking a variant. */
        public Map<String, String> values() {
            return values;
        }

        /** The last key written; null before the first and right after a {@code ,}. */
        public String key() {
            return key;
        }

        /** Whether the end is after a key's {@code :}, so a value goes there; false in a list. */
        public boolean afterColon() {
            return afterColon;
        }
    }

    /** The innermost open frame; null outside any. */
    public Frame top() {
        return frames.isEmpty() ? null : frames.getLast();
    }

    /** Reads {@code text} to its end. */
    public static SnbtCursor at(String text) {
        List<Frame> frames = new ArrayList<>();
        int i = 0;
        int n = text.length();
        int tokenStart = -1;
        String token = null;
        char quote = 0;
        while (i < n) {
            char c = text.charAt(i);
            if (Character.isWhitespace(c)) {
                i++;
                continue;
            }
            Frame top = frames.isEmpty() ? null : frames.getLast();
            switch (c) {
                case '{', '[' -> {
                    if (c == '[' && i + 2 < n && text.charAt(i + 2) == ';') {
                        // typed array: nothing to complete inside
                        int close = text.indexOf(']', i);
                        if (close < 0) {
                            return NONE;
                        }
                        i = close + 1;
                        continue;
                    }
                    frames.add(new Frame(c == '{', top != null && top.compound ? top.key : null, i));
                    i++;
                }
                case '}', ']' -> {
                    if (!frames.isEmpty()) {
                        frames.removeLast();
                    }
                    i++;
                }
                case ',' -> {
                    if (top != null && top.compound) {
                        top.key = null;
                        top.afterColon = false;
                    }
                    i++;
                }
                case ':' -> {
                    if (top != null && top.compound) {
                        top.afterColon = true;
                    }
                    i++;
                }
                case '"', '\'' -> {
                    int close = closingQuote(text, i);
                    if (close < 0) {
                        tokenStart = i;
                        token = unescape(text.substring(i + 1));
                        quote = c;
                        i = n;
                        continue;
                    }
                    word(top, unescape(text.substring(i + 1, close)));
                    i = close + 1;
                }
                case '(' -> {
                    int depth = 0;
                    while (i < n) {
                        char d = text.charAt(i);
                        if (d == '(') {
                            depth++;
                        } else if (d == ')' && --depth == 0) {
                            break;
                        }
                        i++;
                    }
                    if (i >= n) {
                        return NONE;
                    }
                    i++;
                }
                default -> {
                    int start = i;
                    while (i < n && isWordChar(text.charAt(i))) {
                        i++;
                    }
                    if (i == start) {
                        i++;
                        continue;
                    }
                    if (i == n) {
                        tokenStart = start;
                        token = text.substring(start);
                        continue;
                    }
                    word(top, text.substring(start, i));
                }
            }
        }
        return new SnbtCursor(List.copyOf(frames), tokenStart >= 0 ? tokenStart : n, token, quote);
    }

    /** A key, or a value after a key's {@code :}, was read. */
    private static void word(Frame top, String word) {
        if (top == null || !top.compound) {
            return;
        }
        if (!top.afterColon) {
            top.key = word;
            top.keys.add(word);
        } else if (top.key != null) {
            top.values.put(top.key, word);
        }
    }

    private static int closingQuote(String text, int open) {
        char quote = text.charAt(open);
        for (int i = open + 1; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '\\') {
                i++;
            } else if (c == quote) {
                return i;
            }
        }
        return -1;
    }

    private static String unescape(String s) {
        return s.replaceAll("\\\\(.)", "$1");
    }

    /** Whether {@code c} can be part of an unquoted SNBT word. */
    public static boolean isWordChar(char c) {
        return c >= '0' && c <= '9' || c >= 'a' && c <= 'z' || c >= 'A' && c <= 'Z'
                || c == '_' || c == '-' || c == '.' || c == '+';
    }
}
