package com.asdrucorp.intellip.language;

import com.asdrucorp.intellip.language.argument.EntityArgument;
import com.asdrucorp.intellip.language.argument.Readers;
import com.asdrucorp.intellip.language.argument.StructureLexer;

/**
 * Grammar-free highlighting, used where Brigadier could not parse (text after an error) and for macro
 * lines. It guesses token kinds from their shape. Errors are reported by diagnostics, not colors.
 */
public final class FallbackLexer {

    private FallbackLexer() {
    }

    public static void lex(String line, int start, int end, TokenSink sink) {
        int i = start;
        while (i < end) {
            if (Readers.isWhitespace(line.charAt(i))) {
                i++;
                continue;
            }
            int tokenEnd = Readers.findTokenEnd(line, i, end);
            lexToken(line, i, tokenEnd, sink);
            i = tokenEnd;
        }
    }

    private static void lexToken(String line, int start, int end, TokenSink sink) {
        char c = line.charAt(start);
        String token = line.substring(start, end);
        if (c == '@') {
            EntityArgument.highlightSelector(line, start, end, sink);
        } else if (c == '{' || c == '[') {
            StructureLexer.lexSnbt(line, start, end, sink, false);
        } else if (c == '"' || c == '\'') {
            sink.token(start, end, TokenKind.STRING);
        } else if (c == '~' || c == '^') {
            sink.token(start, end, TokenKind.COORDINATE);
        } else if (token.matches("-?\\d+(\\.\\d+)?[bBsSlLfFdDt]?|-?[\\d.]*\\.\\.-?[\\d.]*")) {
            sink.token(start, end, TokenKind.NUMBER);
        } else if (token.equals("true") || token.equals("false")) {
            sink.token(start, end, TokenKind.BOOLEAN);
        } else if (token.indexOf(':') > 0 || c == '#') {
            int dataStart = start;
            while (dataStart < end && line.charAt(dataStart) != '[' && line.charAt(dataStart) != '{') {
                dataStart++;
            }
            sink.token(start, dataStart, TokenKind.RESOURCE_LOCATION);
            if (dataStart < end) {
                StructureLexer.lexSnbt(line, dataStart, end, sink, false);
            }
        } else {
            sink.token(start, end, TokenKind.PLAIN);
        }
    }

    /** Highlights a macro line: the {@code $} prefix and {@code $(name)} placeholders as macros, the rest lexically. */
    public static void lexMacroLine(String line, int dollar, int end, TokenSink sink) {
        sink.token(dollar, dollar + 1, TokenKind.MACRO);
        int segmentStart = dollar + 1;
        int i = segmentStart;
        while (i < end) {
            if (line.charAt(i) == '$' && i + 1 < end && line.charAt(i + 1) == '(') {
                int close = line.indexOf(')', i);
                int placeholderEnd = close < 0 || close >= end ? end : close + 1;
                lex(line, segmentStart, i, sink);
                sink.token(i, placeholderEnd, TokenKind.MACRO);
                i = placeholderEnd;
                segmentStart = i;
            } else {
                i++;
            }
        }
        lex(line, segmentStart, end, sink);
    }
}
