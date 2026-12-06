package com.asdrucorp.intellip.language.snbt;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A tolerant SNBT parser that keeps offsets, like {@code JsonDocument}. It follows the 1.21.5+ syntax (unquoted
 * strings, typed and unsigned numbers, hex and binary forms, {@code [B;]} / {@code [I;]} / {@code [L;]} arrays,
 * {@code true}/{@code false}, {@code bool(…)}, {@code uuid(…)}, mixed lists, trailing commas), which is a superset of
 * what older versions read. It never throws: on the first syntax error it records a {@link Problem} and stops, and
 * returns what it read so far.
 */
public final class SnbtDocument {

    /** A syntax error covering {@code [start, end)} of the parsed text. */
    public record Problem(int start, int end, String message) {
    }

    private static final Pattern NUMBER = Pattern.compile(
            "[+-]?(?:(0[xX][0-9a-fA-F_]+|0[bB][01_]+)|(?:\\d[\\d_]*(?:\\.[\\d_]*)?|\\.\\d[\\d_]*)(?:[eE][+-]?\\d+)?)"
                    + "([uUsS]?[bBsSlLiI]|[fFdD])?");

    private final String text;
    private final int limit;
    private int pos;
    private final List<Problem> problems = new ArrayList<>();
    private SnbtNode root;

    private SnbtDocument(String text, int start, int end) {
        this.text = text;
        this.pos = start;
        this.limit = end;
    }

    /** Parses {@code text[start, end)} as one SNBT value. */
    public static SnbtDocument parse(String text, int start, int end) {
        SnbtDocument doc = new SnbtDocument(text, start, end);
        doc.root = doc.value();
        if (doc.problems.isEmpty()) {
            doc.skipWhitespace();
            if (doc.pos < doc.limit) {
                doc.fail(doc.pos, doc.limit, "Unexpected '" + doc.text.substring(doc.pos, doc.limit) + "' after the value");
            }
        }
        return doc;
    }

    public static SnbtDocument parse(String text) {
        return parse(text, 0, text.length());
    }

    /** The value read, or null if nothing could be read. */
    public SnbtNode root() {
        return root;
    }

    public List<Problem> problems() {
        return problems;
    }

    public Problem firstProblem() {
        return problems.isEmpty() ? null : problems.getFirst();
    }

    // ---- parser ----------------------------------------------------------------------------------------------

    private boolean failed() {
        return !problems.isEmpty();
    }

    private void fail(int start, int end, String message) {
        if (problems.isEmpty()) {
            problems.add(new Problem(start, Math.max(end, start + 1), message));
        }
    }

    private void skipWhitespace() {
        while (pos < limit && Character.isWhitespace(text.charAt(pos))) {
            pos++;
        }
    }

    private static boolean isUnquoted(char c) {
        return (c >= '0' && c <= '9') || (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z')
                || c == '_' || c == '-' || c == '.' || c == '+';
    }

    private SnbtNode value() {
        skipWhitespace();
        if (pos >= limit) {
            fail(Math.max(limit - 1, 0), limit, "Expected a value");
            return null;
        }
        char c = text.charAt(pos);
        return switch (c) {
            case '{' -> compound();
            case '[' -> list();
            case '"', '\'' -> quoted();
            default -> unquotedValue();
        };
    }

    private SnbtNode unquotedValue() {
        int start = pos;
        while (pos < limit && isUnquoted(text.charAt(pos))) {
            pos++;
        }
        if (pos == start) {
            fail(pos, pos + 1, "Unexpected '" + text.charAt(pos) + "'");
            return null;
        }
        String word = text.substring(start, pos);
        if (pos < limit && text.charAt(pos) == '(') {
            return call(start, word);
        }
        if (word.equalsIgnoreCase("true") || word.equalsIgnoreCase("false")) {
            return new SnbtNode.Bool(start, pos, word.equalsIgnoreCase("true"));
        }
        Matcher number = NUMBER.matcher(word);
        if (number.matches()) {
            String suffix = number.group(2);
            boolean hexOrBinary = number.group(1) != null;
            char type = suffix == null ? 0 : Character.toLowerCase(suffix.charAt(suffix.length() - 1));
            boolean floating = !hexOrBinary && (type == 'f' || type == 'd'
                    || word.indexOf('.') >= 0 || word.indexOf('e') >= 0 || word.indexOf('E') >= 0);
            return new SnbtNode.Number(start, pos, word, type, floating);
        }
        return new SnbtNode.Text(start, pos, word, false);
    }

    private SnbtNode call(int start, String name) {
        if (!name.equals("bool") && !name.equals("uuid")) {
            fail(start, pos, "Unknown function '" + name + "'");
            return null;
        }
        pos++;
        SnbtNode argument = value();
        if (failed()) {
            return null;
        }
        skipWhitespace();
        if (pos >= limit || text.charAt(pos) != ')') {
            fail(start, start + name.length() + 1, "Unclosed '('");
            return null;
        }
        pos++;
        return new SnbtNode.Call(start, pos, name, argument);
    }

    private SnbtNode.Text quoted() {
        int start = pos;
        char quote = text.charAt(pos++);
        StringBuilder out = new StringBuilder();
        while (pos < limit) {
            char c = text.charAt(pos);
            if (c == quote) {
                pos++;
                return new SnbtNode.Text(start, pos, out.toString(), true);
            }
            if (c != '\\') {
                out.append(c);
                pos++;
                continue;
            }
            if (!escape(out)) {
                return null;
            }
        }
        fail(start, start + 1, "Unclosed string");
        return null;
    }

    /** Reads the escape at {@code pos} (a backslash) into {@code out}; false after reporting a problem. */
    private boolean escape(StringBuilder out) {
        int start = pos;
        if (start + 1 >= limit) {
            fail(start, limit, "Unclosed string");
            return false;
        }
        char c = text.charAt(start + 1);
        pos = start + 2;
        switch (c) {
            case '\\', '"', '\'' -> out.append(c);
            case 'b' -> out.append('\b');
            case 'f' -> out.append('\f');
            case 'n' -> out.append('\n');
            case 'r' -> out.append('\r');
            case 's' -> out.append(' ');
            case 't' -> out.append('\t');
            case 'x' -> {
                return hexEscape(start, 2, out);
            }
            case 'u' -> {
                return hexEscape(start, 4, out);
            }
            case 'U' -> {
                return hexEscape(start, 8, out);
            }
            case 'N' -> {
                int close = text.indexOf('}', pos);
                if (pos >= limit || text.charAt(pos) != '{' || close < 0 || close >= limit) {
                    fail(start, pos, "Expected '\\N{name}'");
                    return false;
                }
                out.append('?');
                pos = close + 1;
            }
            default -> {
                fail(start, pos, "Invalid escape sequence '\\" + c + "'");
                return false;
            }
        }
        return true;
    }

    private boolean hexEscape(int start, int digits, StringBuilder out) {
        int value = 0;
        for (int i = 0; i < digits; i++) {
            int digit = pos < limit ? Character.digit(text.charAt(pos), 16) : -1;
            if (digit < 0) {
                fail(start, Math.min(pos + 1, limit), "Expected " + digits + " hex digits after '\\" + text.charAt(start + 1) + "'");
                return false;
            }
            value = value * 16 + digit;
            pos++;
        }
        if (!Character.isValidCodePoint(value)) {
            fail(start, pos, "Invalid code point in escape sequence");
            return false;
        }
        out.appendCodePoint(value);
        return true;
    }

    private SnbtNode compound() {
        int start = pos++;
        List<SnbtNode.Entry> entries = new ArrayList<>();
        while (true) {
            skipWhitespace();
            if (pos >= limit) {
                fail(start, start + 1, "Unclosed '{'");
                break;
            }
            if (text.charAt(pos) == '}') {
                pos++;
                break;
            }
            int keyStart = pos;
            String key = key();
            if (key == null) {
                break;
            }
            int keyEnd = pos;
            skipWhitespace();
            if (pos >= limit || text.charAt(pos) != ':') {
                int at = Math.min(pos, limit);
                fail(at, at + 1, "Expected ':' after key '" + key + "'");
                entries.add(new SnbtNode.Entry(key, keyStart, keyEnd, null));
                break;
            }
            pos++;
            SnbtNode value = value();
            entries.add(new SnbtNode.Entry(key, keyStart, keyEnd, value));
            if (failed()) {
                break;
            }
            skipWhitespace();
            if (pos < limit && text.charAt(pos) == ',') {
                pos++;
            } else if (pos < limit && text.charAt(pos) == '}') {
                pos++;
                break;
            } else if (pos >= limit) {
                fail(start, start + 1, "Unclosed '{'");
                break;
            } else {
                fail(pos, pos + 1, "Expected ',' or '}'");
                break;
            }
        }
        return new SnbtNode.Compound(start, pos, entries);
    }

    private String key() {
        char c = text.charAt(pos);
        if (c == '"' || c == '\'') {
            SnbtNode.Text string = quoted();
            return string == null ? null : string.value();
        }
        int start = pos;
        while (pos < limit && isUnquoted(text.charAt(pos))) {
            pos++;
        }
        if (pos == start) {
            fail(pos, pos + 1, "Expected a key, found '" + c + "'");
            return null;
        }
        return text.substring(start, pos);
    }

    private SnbtNode list() {
        int start = pos++;
        skipWhitespace();
        char type = 0;
        if (pos < limit && (text.charAt(pos) == 'B' || text.charAt(pos) == 'I' || text.charAt(pos) == 'L')) {
            int after = pos + 1;
            while (after < limit && Character.isWhitespace(text.charAt(after))) {
                after++;
            }
            if (after < limit && text.charAt(after) == ';') {
                type = text.charAt(pos);
                pos = after + 1;
            }
        }
        List<SnbtNode> elements = new ArrayList<>();
        while (true) {
            skipWhitespace();
            if (pos >= limit) {
                fail(start, start + 1, "Unclosed '['");
                break;
            }
            if (text.charAt(pos) == ']') {
                pos++;
                break;
            }
            SnbtNode element = value();
            if (element != null) {
                elements.add(element);
            }
            if (failed()) {
                break;
            }
            if (type != 0 && element != null) {
                checkArrayElement(type, element);
                if (failed()) {
                    break;
                }
            }
            skipWhitespace();
            if (pos < limit && text.charAt(pos) == ',') {
                pos++;
            } else if (pos < limit && text.charAt(pos) == ']') {
                pos++;
                break;
            } else if (pos >= limit) {
                fail(start, start + 1, "Unclosed '['");
                break;
            } else {
                fail(pos, pos + 1, "Expected ',' or ']'");
                break;
            }
        }
        return type == 0 ? new SnbtNode.ListNode(start, pos, elements) : new SnbtNode.ArrayNode(start, pos, type, elements);
    }

    private void checkArrayElement(char type, SnbtNode element) {
        boolean ok = switch (element) {
            case SnbtNode.Number n -> !n.floating();
            case SnbtNode.Bool _ -> type == 'B';
            default -> false;
        };
        if (!ok) {
            String expected = type == 'B' ? "a byte" : type == 'I' ? "an int" : "a long";
            fail(element.start(), element.end(), "Expected " + expected + " in [" + type + ";…]");
        }
    }
}
