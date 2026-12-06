package com.asdrucorp.intellip.language.json;

import com.asdrucorp.intellip.language.SemanticToken;
import com.asdrucorp.intellip.language.TokenCollector;
import com.asdrucorp.intellip.language.TokenKind;

import java.util.List;

/**
 * Highlights one line of JSON, the way JetBrains IDEs color JSON: keys (a string followed by {@code :}) as
 * {@link TokenKind#NBT_KEY}, other strings as {@link TokenKind#STRING}, {@code true}/{@code false}/{@code null} as
 * {@link TokenKind#BOOLEAN}. JSON strings cannot span lines, so one line is enough to lex exactly; only a key whose
 * colon is on the next line is colored as a string. Errors are squiggles from the parser, not colors.
 */
final class JsonLexer {

    private JsonLexer() {
    }

    static List<SemanticToken> highlight(String line) {
        TokenCollector tokens = new TokenCollector();
        int length = line.length();
        int i = 0;
        while (i < length) {
            char c = line.charAt(i);
            if (Character.isWhitespace(c)) {
                i++;
            } else if (c == '"') {
                int end = stringEnd(line, i);
                int next = end;
                while (next < length && Character.isWhitespace(line.charAt(next))) {
                    next++;
                }
                boolean key = next < length && line.charAt(next) == ':';
                tokens.token(i, end, key ? TokenKind.NBT_KEY : TokenKind.STRING);
                i = end;
            } else if (c == '/' && i + 1 < length && line.charAt(i + 1) == '/') {
                tokens.token(i, length, TokenKind.COMMENT);
                i = length;
            } else if (c == '-' || c >= '0' && c <= '9') {
                int end = i + 1;
                while (end < length && (Character.isLetterOrDigit(line.charAt(end)) || line.charAt(end) == '.'
                        || line.charAt(end) == '+' || line.charAt(end) == '-')) {
                    end++;
                }
                tokens.token(i, end, TokenKind.NUMBER);
                i = end;
            } else if (Character.isLetter(c) || c == '_') {
                int end = JsonDocument.wordEnd(line, i);
                String word = line.substring(i, end);
                boolean keyword = word.equals("true") || word.equals("false") || word.equals("null");
                tokens.token(i, end, keyword ? TokenKind.BOOLEAN : TokenKind.PLAIN);
                i = end;
            } else if ("{}[],:".indexOf(c) >= 0) {
                tokens.token(i, i + 1, TokenKind.PUNCTUATION);
                i++;
            } else {
                tokens.token(i, i + 1, TokenKind.PLAIN);
                i++;
            }
        }
        return tokens.build();
    }

    /** The offset after the closing quote of the string at {@code start}, or the line end if it is not closed. */
    static int stringEnd(String line, int start) {
        int i = start + 1;
        while (i < line.length()) {
            char c = line.charAt(i);
            if (c == '\\') {
                i += 2;
            } else if (c == '"') {
                return i + 1;
            } else {
                i++;
            }
        }
        return line.length();
    }
}
