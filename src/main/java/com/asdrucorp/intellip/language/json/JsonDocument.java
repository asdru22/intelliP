package com.asdrucorp.intellip.language.json;

import com.asdrucorp.intellip.language.json.JsonNode.ArrayNode;
import com.asdrucorp.intellip.language.json.JsonNode.LiteralNode;
import com.asdrucorp.intellip.language.json.JsonNode.Member;
import com.asdrucorp.intellip.language.json.JsonNode.NumberNode;
import com.asdrucorp.intellip.language.json.JsonNode.ObjectNode;
import com.asdrucorp.intellip.language.json.JsonNode.StringNode;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.regex.Pattern;

/**
 * A parsed JSON document: a tolerant tree plus the syntax problems found on the way. Parsing never fails; after an
 * error it recovers at the next comma or bracket, so the rest of the document still has a tree.
 *
 * <p>The syntax is strict JSON (RFC 8259), the way the game reads data pack files: no comments, no trailing commas, no
 * single quotes, no unquoted keys.
 *
 * @param root     the top-level value, or null for an empty document
 * @param problems syntax errors in document order, offsets absolute and end exclusive
 */
public record JsonDocument(JsonNode root, List<Problem> problems) {

    public record Problem(int start, int end, String message) {
    }

    public static JsonDocument parse(String text) {
        return new Parser(text).parse();
    }

    private enum Type { LBRACE, RBRACE, LBRACKET, RBRACKET, COLON, COMMA, STRING, NUMBER, WORD, OTHER, EOF }

    private record Token(Type type, int start, int end, String value, boolean closed) {
    }

    private static final class Parser {

        private static final Pattern NUMBER = Pattern.compile("-?(0|[1-9][0-9]*)(\\.[0-9]+)?([eE][+-]?[0-9]+)?");
        private static final int MAX_DEPTH = 512;

        private final String text;
        private final List<Problem> problems = new ArrayList<>();
        private final List<Token> tokens = new ArrayList<>();
        private int index;
        private int depth;

        Parser(String text) {
            this.text = text;
        }

        JsonDocument parse() {
            tokenize();
            if (current().type() == Type.EOF) {
                return new JsonDocument(null, List.copyOf(problems));
            }
            JsonNode root = value();
            if (root != null && current().type() != Type.EOF) {
                problem(current(), "Unexpected content after the end of the JSON value");
            }
            problems.sort(Comparator.comparingInt(Problem::start));
            return new JsonDocument(root, List.copyOf(problems));
        }

        // ---- parser ----

        private JsonNode value() {
            Token token = current();
            return switch (token.type()) {
                case LBRACE -> nested(true);
                case LBRACKET -> nested(false);
                case STRING -> {
                    advance();
                    yield new StringNode(token.start(), token.end(), token.value(), token.closed(), true);
                }
                case NUMBER -> {
                    advance();
                    yield new NumberNode(token.start(), token.end());
                }
                case WORD -> {
                    advance();
                    LiteralNode literal = new LiteralNode(token.start(), token.end(), token.value());
                    if (!literal.isKeyword()) {
                        problem(token.start(), token.end(), "Unexpected '" + token.value()
                                + "': strings must be in double quotes");
                    }
                    yield literal;
                }
                default -> {
                    problem(token, "Expected a value");
                    yield null;
                }
            };
        }

        private JsonNode nested(boolean object) {
            if (depth >= MAX_DEPTH) {
                problem(current(), "Too deeply nested");
                skipNested();
                return null;
            }
            depth++;
            try {
                return object ? object() : array();
            } finally {
                depth--;
            }
        }

        private ObjectNode object() {
            Token open = current();
            advance();
            List<Member> members = new ArrayList<>();
            while (true) {
                Token token = current();
                switch (token.type()) {
                    case RBRACE -> {
                        advance();
                        return new ObjectNode(open.start(), token.end(), List.copyOf(members), true);
                    }
                    case EOF, RBRACKET -> {
                        problem(open.start(), open.end(), "'{' is never closed");
                        return new ObjectNode(open.start(), lastEnd(open), List.copyOf(members), false);
                    }
                    case COMMA -> {
                        problem(token, "Unexpected ','");
                        advance();
                    }
                    case STRING, WORD -> {
                        members.add(member(token));
                        separator(Type.RBRACE, "'}'");
                    }
                    case LBRACE, LBRACKET -> {
                        problem(token, "Expected a key in double quotes");
                        nested(token.type() == Type.LBRACE);
                    }
                    default -> {
                        problem(token, "Expected a key in double quotes");
                        advance();
                    }
                }
            }
        }

        private Member member(Token keyToken) {
            advance();
            boolean quoted = keyToken.type() == Type.STRING;
            if (!quoted) {
                problem(keyToken, "Keys must be in double quotes");
            }
            StringNode key = new StringNode(keyToken.start(), keyToken.end(), keyToken.value(), keyToken.closed(), quoted);
            int colon = -1;
            if (current().type() == Type.COLON) {
                colon = current().start();
                advance();
            } else {
                problem(keyToken, "Expected ':' after the key");
                Type next = current().type();
                if (next != Type.LBRACE && next != Type.LBRACKET && next != Type.NUMBER) {
                    return new Member(key, -1, null);
                }
            }
            Type next = current().type();
            if (next == Type.RBRACE || next == Type.COMMA || next == Type.RBRACKET || next == Type.EOF) {
                problem(colon, colon + 1, "Expected a value");
                return new Member(key, colon, null);
            }
            JsonNode value = value();
            if (value == null && next != Type.COLON) {
                advance();
            }
            return new Member(key, colon, value);
        }

        private ArrayNode array() {
            Token open = current();
            advance();
            List<JsonNode> items = new ArrayList<>();
            while (true) {
                Token token = current();
                switch (token.type()) {
                    case RBRACKET -> {
                        advance();
                        return new ArrayNode(open.start(), token.end(), List.copyOf(items), true);
                    }
                    case EOF, RBRACE -> {
                        problem(open.start(), open.end(), "'[' is never closed");
                        return new ArrayNode(open.start(), lastEnd(open), List.copyOf(items), false);
                    }
                    case COMMA -> {
                        problem(token, "Unexpected ','");
                        advance();
                    }
                    case COLON, OTHER -> {
                        problem(token, "Expected a value");
                        advance();
                    }
                    default -> {
                        JsonNode item = value();
                        if (item != null) {
                            items.add(item);
                        }
                        separator(Type.RBRACKET, "']'");
                    }
                }
            }
        }

        /** After a member or item: a comma (not followed by the closer), the closer, or a missing comma. */
        private void separator(Type closer, String closerText) {
            Token token = current();
            if (token.type() == Type.COMMA) {
                advance();
                if (current().type() == closer) {
                    problem(token, "Trailing comma is not allowed");
                }
            } else if (token.type() != closer && token.type() != Type.EOF
                    && token.type() != Type.RBRACE && token.type() != Type.RBRACKET) {
                problem(token, "Expected ',' or " + closerText);
                if (!startsValue(token.type())) {
                    advance();
                }
            }
        }

        private static boolean startsValue(Type type) {
            return switch (type) {
                case LBRACE, LBRACKET, STRING, NUMBER, WORD -> true;
                default -> false;
            };
        }

        private void skipNested() {
            int level = 0;
            do {
                Type type = current().type();
                if (type == Type.LBRACE || type == Type.LBRACKET) {
                    level++;
                } else if (type == Type.RBRACE || type == Type.RBRACKET) {
                    level--;
                } else if (type == Type.EOF) {
                    return;
                }
                advance();
            } while (level > 0);
        }

        private int lastEnd(Token open) {
            return index > 0 ? Math.max(open.end(), tokens.get(index - 1).end()) : open.end();
        }

        private Token current() {
            return tokens.get(index);
        }

        private void advance() {
            if (index < tokens.size() - 1) {
                index++;
            }
        }

        private void problem(Token token, String message) {
            if (token.type() == Type.EOF) {
                problem(Math.max(0, text.length() - 1), text.length(), message);
            } else {
                problem(token.start(), token.end(), message);
            }
        }

        private void problem(int start, int end, String message) {
            problems.add(new Problem(start, Math.max(end, start + 1), message));
        }

        // ---- tokenizer ----

        private void tokenize() {
            int i = 0;
            int length = text.length();
            while (i < length) {
                char c = text.charAt(i);
                if (c == ' ' || c == '\t' || c == '\n' || c == '\r') {
                    i++;
                } else if (c == '/' && i + 1 < length && (text.charAt(i + 1) == '/' || text.charAt(i + 1) == '*')) {
                    i = comment(i);
                } else if (c == '"') {
                    i = string(i);
                } else if (c == '-' || c >= '0' && c <= '9') {
                    int end = i + 1;
                    while (end < length && isNumberChar(text.charAt(end))) {
                        end++;
                    }
                    if (!NUMBER.matcher(text.substring(i, end)).matches()) {
                        problem(i, end, "Invalid number '" + text.substring(i, end) + "'");
                    }
                    tokens.add(new Token(Type.NUMBER, i, end, null, true));
                    i = end;
                } else if (Character.isLetter(c) || c == '_') {
                    int end = wordEnd(text, i);
                    tokens.add(new Token(Type.WORD, i, end, text.substring(i, end), true));
                    i = end;
                } else {
                    Type type = switch (c) {
                        case '{' -> Type.LBRACE;
                        case '}' -> Type.RBRACE;
                        case '[' -> Type.LBRACKET;
                        case ']' -> Type.RBRACKET;
                        case ':' -> Type.COLON;
                        case ',' -> Type.COMMA;
                        default -> Type.OTHER;
                    };
                    if (type == Type.OTHER) {
                        problem(i, i + 1, c == '\'' ? "Strings must be in double quotes" : "Unexpected character '" + c + "'");
                    }
                    tokens.add(new Token(type, i, i + 1, null, true));
                    i++;
                }
            }
            tokens.add(new Token(Type.EOF, length, length, null, true));
        }

        private int comment(int start) {
            int end;
            if (text.charAt(start + 1) == '/') {
                end = text.indexOf('\n', start);
                end = end < 0 ? text.length() : end;
            } else {
                end = text.indexOf("*/", start + 2);
                end = end < 0 ? text.length() : end + 2;
            }
            problem(start, end, "Comments are not allowed in JSON");
            return end;
        }

        private int string(int start) {
            StringBuilder value = new StringBuilder();
            int i = start + 1;
            int length = text.length();
            while (i < length) {
                char c = text.charAt(i);
                if (c == '"') {
                    tokens.add(new Token(Type.STRING, start, i + 1, value.toString(), true));
                    return i + 1;
                }
                if (c == '\n' || c == '\r') {
                    break;
                }
                if (c == '\\') {
                    i = escape(i, value);
                    continue;
                }
                if (c < 0x20) {
                    problem(i, i + 1, "Control characters must be escaped in strings");
                }
                value.append(c);
                i++;
            }
            problem(start, i, "Missing closing quote");
            tokens.add(new Token(Type.STRING, start, i, value.toString(), false));
            return i;
        }

        /** Decodes the escape at {@code i} (a backslash); returns the offset after it. */
        private int escape(int i, StringBuilder value) {
            if (i + 1 >= text.length() || text.charAt(i + 1) == '\n' || text.charAt(i + 1) == '\r') {
                problem(i, i + 1, "Unfinished escape sequence");
                return i + 1;
            }
            char e = text.charAt(i + 1);
            switch (e) {
                case '"', '\\', '/' -> value.append(e);
                case 'b' -> value.append('\b');
                case 'f' -> value.append('\f');
                case 'n' -> value.append('\n');
                case 'r' -> value.append('\r');
                case 't' -> value.append('\t');
                case 'u' -> {
                    int end = i + 6;
                    if (end <= text.length() && text.substring(i + 2, end).chars().allMatch(Parser::isHex)) {
                        value.append((char) Integer.parseInt(text.substring(i + 2, end), 16));
                        return end;
                    }
                    problem(i, Math.min(end, text.length()), "Invalid unicode escape, expected \\u and 4 hex digits");
                    return i + 2;
                }
                default -> problem(i, i + 2, "Invalid escape sequence '\\" + e + "'");
            }
            return i + 2;
        }

        private static boolean isHex(int c) {
            return c >= '0' && c <= '9' || c >= 'a' && c <= 'f' || c >= 'A' && c <= 'F';
        }

        private static boolean isNumberChar(char c) {
            return c >= '0' && c <= '9' || c == '.' || c == 'e' || c == 'E' || c == '+' || c == '-';
        }

    }

    /** The end of the bare word at {@code start}; a colon right after it ({@code {type: 1}}) is not part of it. */
    static int wordEnd(String text, int start) {
        int end = start + 1;
        while (end < text.length() && isWordChar(text.charAt(end))) {
            end++;
        }
        while (end > start + 1 && text.charAt(end - 1) == ':') {
            end--;
        }
        return end;
    }

    /** Characters of a bare word: letters, digits and the characters of a resource location. */
    static boolean isWordChar(char c) {
        return Character.isLetterOrDigit(c) || c == '_' || c == '-' || c == '.' || c == ':' || c == '/';
    }
}
