package com.asdrucorp.intellip.language.argument;

import com.asdrucorp.intellip.language.TokenKind;
import com.asdrucorp.intellip.language.TokenSink;

/**
 * Lexical highlighting for structured argument text: SNBT / JSON, NBT paths, and {@code [key=value]}
 * option lists (selector options, block states, item components). Lexing only: validation is the
 * parser's job.
 */
public final class StructureLexer {

    private static final String PUNCTUATION = "{}[](),;:=";
    private static final String WORD_BREAK = " \t{}[](),;:=\"'";

    private StructureLexer() {
    }

    /** Highlights SNBT or JSON. In {@code pathMode} (NBT paths) bare words are keys. */
    public static void lexSnbt(String s, int start, int end, TokenSink sink, boolean pathMode) {
        int i = start;
        while (i < end) {
            char c = s.charAt(i);
            if (Readers.isWhitespace(c)) {
                i++;
            } else if (c == '"' || c == '\'') {
                int j = Readers.skipQuoted(s, i, end);
                sink.token(i, j, pathMode || isFollowedByColon(s, j, end) ? TokenKind.NBT_KEY : TokenKind.STRING);
                i = j;
            } else if (PUNCTUATION.indexOf(c) >= 0) {
                sink.token(i, i + 1, TokenKind.PUNCTUATION);
                i++;
            } else if (startsNumber(s, i, end)) {
                int j = scanNumber(s, i, end);
                sink.token(i, j, TokenKind.NUMBER);
                i = j;
            } else {
                int j = i;
                while (j < end && WORD_BREAK.indexOf(s.charAt(j)) < 0) {
                    j++;
                }
                if (j == i) {
                    j = i + 1;
                }
                String word = s.substring(i, j);
                TokenKind kind;
                if (pathMode || isFollowedByColon(s, j, end)) {
                    kind = TokenKind.NBT_KEY;
                } else if (word.equals("true") || word.equals("false")) {
                    kind = TokenKind.BOOLEAN;
                } else {
                    kind = TokenKind.STRING;
                }
                sink.token(i, j, kind);
                i = j;
            }
        }
    }

    /**
     * Highlights a {@code [key=value,...]} (or {@code {key=value}}) option list whose opening bracket is
     * at {@code open}. Used for selector options, block states and item components.
     */
    public static void lexOptions(String s, int open, int end, TokenSink sink) {
        sink.token(open, open + 1, TokenKind.PUNCTUATION);
        char close = s.charAt(open) == '{' ? '}' : ']';
        int i = open + 1;
        boolean expectingKey = true;
        while (i < end) {
            char c = s.charAt(i);
            if (Readers.isWhitespace(c)) {
                i++;
            } else if (c == close) {
                sink.token(i, i + 1, TokenKind.PUNCTUATION);
                return;
            } else if (c == ',') {
                sink.token(i, i + 1, TokenKind.PUNCTUATION);
                expectingKey = true;
                i++;
            } else if (c == '=' || c == '~') {
                sink.token(i, i + 1, TokenKind.PUNCTUATION);
                expectingKey = false;
                i++;
            } else if (c == '!') {
                sink.token(i, i + 1, TokenKind.OPERATOR);
                i++;
            } else if (expectingKey) {
                int j = i;
                while (j < end && "=~,!".indexOf(s.charAt(j)) < 0 && s.charAt(j) != close
                        && !Readers.isWhitespace(s.charAt(j))) {
                    j++;
                }
                sink.token(i, Math.max(j, i + 1), TokenKind.NBT_KEY);
                i = Math.max(j, i + 1);
            } else {
                i = lexOptionValue(s, i, end, close, sink);
            }
        }
    }

    private static int lexOptionValue(String s, int i, int end, char close, TokenSink sink) {
        char c = s.charAt(i);
        if (c == '{' || c == '[') {
            int groupEnd = Readers.findGroupEnd(s, i, end);
            int j = groupEnd < 0 ? end : groupEnd;
            String keyBefore = keyBefore(s, i);
            if (c == '{' && (keyBefore.equals("scores") || keyBefore.equals("advancements"))) {
                lexOptions(s, i, j, sink);
            } else {
                lexSnbt(s, i, j, sink, false);
            }
            return j;
        }
        if (c == '"' || c == '\'') {
            int j = Readers.skipQuoted(s, i, end);
            sink.token(i, j, TokenKind.STRING);
            return j;
        }
        int j = i;
        while (j < end && s.charAt(j) != ',' && s.charAt(j) != close && !Readers.isWhitespace(s.charAt(j))) {
            j++;
        }
        String value = s.substring(i, j);
        TokenKind kind;
        if (value.equals("true") || value.equals("false")) {
            kind = TokenKind.BOOLEAN;
        } else if (value.matches("-?[0-9.]*\\.\\.?-?[0-9.]*|-?[0-9]+(\\.[0-9]+)?[bBsSlLfFdD]?")) {
            kind = TokenKind.NUMBER;
        } else if (value.indexOf(':') >= 0 || value.startsWith("#")) {
            kind = TokenKind.RESOURCE_LOCATION;
        } else {
            kind = TokenKind.IDENTIFIER;
        }
        sink.token(i, Math.max(j, i + 1), kind);
        return Math.max(j, i + 1);
    }

    /** The option key written just before {@code =} at position {@code valueStart}, or "". */
    private static String keyBefore(String s, int valueStart) {
        int eq = valueStart - 1;
        while (eq >= 0 && (Readers.isWhitespace(s.charAt(eq)) || s.charAt(eq) == '!')) {
            eq--;
        }
        if (eq < 0 || s.charAt(eq) != '=') {
            return "";
        }
        int j = eq - 1;
        while (j >= 0 && Readers.isWhitespace(s.charAt(j))) {
            j--;
        }
        int keyEnd = j + 1;
        while (j >= 0 && (Character.isLetterOrDigit(s.charAt(j)) || s.charAt(j) == '_')) {
            j--;
        }
        return s.substring(j + 1, keyEnd);
    }

    private static boolean isFollowedByColon(String s, int i, int end) {
        int j = i;
        while (j < end && Readers.isWhitespace(s.charAt(j))) {
            j++;
        }
        return j < end && s.charAt(j) == ':';
    }

    static boolean startsNumber(String s, int i, int end) {
        char c = s.charAt(i);
        if (c >= '0' && c <= '9') {
            return true;
        }
        return (c == '-' || c == '+' || c == '.') && i + 1 < end && Character.isDigit(s.charAt(i + 1));
    }

    private static int scanNumber(String s, int i, int end) {
        int j = i + 1;
        while (j < end) {
            char c = s.charAt(j);
            if (Character.isDigit(c) || c == '.' || c == 'e' || c == 'E'
                    || ((c == '-' || c == '+') && (s.charAt(j - 1) == 'e' || s.charAt(j - 1) == 'E'))) {
                j++;
            } else {
                break;
            }
        }
        if (j < end && "bBsSlLfFdD".indexOf(s.charAt(j)) >= 0) {
            j++;
        }
        return j;
    }
}
