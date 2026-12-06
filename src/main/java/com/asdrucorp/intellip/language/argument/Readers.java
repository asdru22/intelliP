package com.asdrucorp.intellip.language.argument;

import com.mojang.brigadier.LiteralMessage;
import com.mojang.brigadier.StringReader;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.exceptions.SimpleCommandExceptionType;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;

import java.util.ArrayDeque;
import java.util.Collection;
import java.util.Deque;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;

/** Shared low-level reading, bracket-matching and suggestion helpers for argument types and lexers. */
public final class Readers {

    private Readers() {
    }

    public static boolean isWhitespace(char c) {
        return c == ' ' || c == '\t';
    }

    public static boolean isResourceChar(char c) {
        return (c >= '0' && c <= '9') || (c >= 'a' && c <= 'z')
                || c == '_' || c == '-' || c == '.' || c == ':' || c == '/';
    }

    public static boolean isOpenBracket(char c) {
        return c == '{' || c == '[' || c == '(';
    }

    private static char closing(char open) {
        return switch (open) {
            case '{' -> '}';
            case '[' -> ']';
            default -> ')';
        };
    }

    /** Index just after the closing quote of the quoted string starting at {@code i}, or {@code limit}. */
    public static int skipQuoted(String s, int i, int limit) {
        char quote = s.charAt(i);
        int j = i + 1;
        while (j < limit) {
            char c = s.charAt(j);
            if (c == '\\') {
                j += 2;
                continue;
            }
            if (c == quote) {
                return j + 1;
            }
            j++;
        }
        return limit;
    }

    /**
     * Index just after the bracket that closes the group opened at {@code open}, skipping quoted
     * strings. Returns -1 if the group is not closed before {@code limit}.
     */
    public static int findGroupEnd(String s, int open, int limit) {
        Deque<Character> expected = new ArrayDeque<>();
        int i = open;
        while (i < limit) {
            char c = s.charAt(i);
            if (c == '"' || c == '\'') {
                i = skipQuoted(s, i, limit);
                continue;
            }
            if (isOpenBracket(c)) {
                expected.push(closing(c));
            } else if (c == '}' || c == ']' || c == ')') {
                if (expected.isEmpty() || expected.peek() != c) {
                    return -1;
                }
                expected.pop();
                if (expected.isEmpty()) {
                    return i + 1;
                }
            }
            i++;
        }
        return -1;
    }

    /** End of the whitespace-delimited token starting at {@code i}, treating bracket groups and quotes as atomic. */
    public static int findTokenEnd(String s, int i, int limit) {
        int j = i;
        while (j < limit) {
            char c = s.charAt(j);
            if (isWhitespace(c)) {
                return j;
            }
            if (c == '"' || c == '\'') {
                j = skipQuoted(s, j, limit);
            } else if (isOpenBracket(c)) {
                int end = findGroupEnd(s, j, limit);
                j = end < 0 ? limit : end;
            } else {
                j++;
            }
        }
        return limit;
    }

    /** Reads a whitespace-delimited token whose brackets must balance. */
    public static void readBalancedToken(StringReader reader) throws CommandSyntaxException {
        String s = reader.getString();
        int start = reader.getCursor();
        int j = start;
        while (j < s.length() && !isWhitespace(s.charAt(j))) {
            char c = s.charAt(j);
            if (c == '"' || c == '\'') {
                int end = skipQuoted(s, j, s.length());
                if (end == s.length() && (end - 1 <= j || s.charAt(end - 1) != c)) {
                    reader.setCursor(j);
                    throw error(reader, "Unclosed quoted string");
                }
                j = end;
            } else if (isOpenBracket(c)) {
                int end = findGroupEnd(s, j, s.length());
                if (end < 0) {
                    reader.setCursor(j);
                    throw error(reader, "Unclosed '" + c + "'");
                }
                j = end;
            } else {
                j++;
            }
        }
        if (j == start) {
            throw error(reader, "Expected a value");
        }
        reader.setCursor(j);
    }

    /** Reads everything up to the next whitespace. */
    public static String readWord(StringReader reader, String expected) throws CommandSyntaxException {
        int start = reader.getCursor();
        while (reader.canRead() && !isWhitespace(reader.peek())) {
            reader.skip();
        }
        if (reader.getCursor() == start) {
            throw error(reader, "Expected " + expected);
        }
        return reader.getString().substring(start, reader.getCursor());
    }

    public static CommandSyntaxException error(StringReader reader, String message) {
        return new SimpleCommandExceptionType(new LiteralMessage(message)).createWithContext(reader);
    }

    /**
     * Suggests every candidate matching what has been typed. Like vanilla, a candidate matches when it
     * starts with the input, or when one of its {@code _ : / .}-separated segments does, so
     * {@code stone} finds {@code minecraft:stone} and {@code polished_andesite}.
     */
    public static CompletableFuture<Suggestions> suggest(Collection<String> candidates, SuggestionsBuilder builder) {
        String typed = builder.getRemainingLowerCase();
        for (String candidate : candidates) {
            if (matches(candidate, typed) && !candidate.equals(typed)) {
                builder.suggest(candidate);
            }
        }
        return builder.buildFuture();
    }

    static boolean matches(String candidate, String typed) {
        String lower = candidate.toLowerCase(Locale.ROOT);
        if (lower.startsWith("#") && typed.startsWith("#")) {
            // A tag: match the id after '#' the same way as a plain id.
            return matches(lower.substring(1), typed.substring(1));
        }
        if (lower.startsWith(typed)) {
            return true;
        }
        for (int i = 0; i < lower.length() - 1; i++) {
            char c = lower.charAt(i);
            if ((c == '_' || c == ':' || c == '/' || c == '.') && lower.startsWith(typed, i + 1)) {
                return true;
            }
        }
        return false;
    }
}
