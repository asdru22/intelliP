package com.asdrucorp.intellip.language.json;

import java.util.Optional;

/**
 * Reformats JSON text the way vanilla files are written: two spaces per level, one member or element per line,
 * {@code "key": value}, empty objects and arrays as {@code {}} and {@code []}. Works on tokens, so strings, numbers and
 * keywords keep their exact spelling (escapes, {@code 1.0}, {@code 1e3}) and member order stays.
 */
public final class JsonFormatter {

    private static final String INDENT = "  ";

    private JsonFormatter() {
    }

    /**
     * {@code text} reformatted, ending with the line break it ended with (if any), or empty when the text is not valid
     * JSON: a file with syntax errors is left alone.
     */
    public static Optional<String> format(String text) {
        if (text.isBlank() || !JsonDocument.parse(text).problems().isEmpty()) {
            return Optional.empty();
        }
        String lineBreak = text.contains("\r\n") ? "\r\n" : "\n";
        StringBuilder out = new StringBuilder(text.length() + 64);
        int depth = 0;
        int i = 0;
        int length = text.length();
        while (i < length) {
            char c = text.charAt(i);
            if (Character.isWhitespace(c)) {
                i++;
                continue;
            }
            switch (c) {
                case '{', '[' -> {
                    char close = c == '{' ? '}' : ']';
                    int next = skipWhitespace(text, i + 1);
                    if (next < length && text.charAt(next) == close) {
                        out.append(c).append(close);
                        i = next + 1;
                    } else {
                        depth++;
                        out.append(c);
                        newLine(out, lineBreak, depth);
                        i++;
                    }
                }
                case '}', ']' -> {
                    depth--;
                    newLine(out, lineBreak, depth);
                    out.append(c);
                    i++;
                }
                case ',' -> {
                    out.append(',');
                    newLine(out, lineBreak, depth);
                    i++;
                }
                case ':' -> {
                    out.append(": ");
                    i++;
                }
                case '"' -> {
                    int end = stringEnd(text, i);
                    out.append(text, i, end);
                    i = end;
                }
                default -> {
                    int end = i;
                    while (end < length && !Character.isWhitespace(text.charAt(end))
                            && "{}[],:\"".indexOf(text.charAt(end)) < 0) {
                        end++;
                    }
                    out.append(text, i, end);
                    i = end;
                }
            }
        }
        if (text.endsWith("\n")) {
            out.append(lineBreak);
        }
        return Optional.of(out.toString());
    }

    private static void newLine(StringBuilder out, String lineBreak, int depth) {
        out.append(lineBreak);
        out.append(INDENT.repeat(Math.max(0, depth)));
    }

    private static int skipWhitespace(String text, int from) {
        int i = from;
        while (i < text.length() && Character.isWhitespace(text.charAt(i))) {
            i++;
        }
        return i;
    }

    /** The offset just past the string starting at {@code start} (its opening quote). */
    private static int stringEnd(String text, int start) {
        int i = start + 1;
        while (i < text.length()) {
            char c = text.charAt(i);
            if (c == '\\') {
                i += 2;
            } else if (c == '"') {
                return i + 1;
            } else {
                i++;
            }
        }
        return text.length();
    }
}
