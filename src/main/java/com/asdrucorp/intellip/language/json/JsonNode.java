package com.asdrucorp.intellip.language.json;

import java.util.List;

/**
 * A node of a {@link JsonDocument}: a tolerant syntax tree that keeps every offset (absolute document offsets, end
 * exclusive), so incomplete documents still give completion and links something to work with.
 */
public sealed interface JsonNode {

    int start();

    int end();

    /**
     * {@code { ... }}.
     *
     * @param closed whether the closing brace was found; if not, {@code end} is the end of the last member
     */
    record ObjectNode(int start, int end, List<Member> members, boolean closed) implements JsonNode {

        /** The value of the first member named {@code key}, or null. */
        public JsonNode get(String key) {
            for (Member member : members) {
                if (member.key().value().equals(key)) {
                    return member.value();
                }
            }
            return null;
        }
    }

    /**
     * One {@code "key": value} pair.
     *
     * @param colon offset of the colon, or -1 if it is missing
     * @param value the value, or null if it is missing
     */
    record Member(StringNode key, int colon, JsonNode value) {
    }

    /** {@code [ ... ]}; see {@link ObjectNode} for {@code closed}. */
    record ArrayNode(int start, int end, List<JsonNode> items, boolean closed) implements JsonNode {
    }

    /**
     * A string. {@code start} is the opening quote.
     *
     * @param value  the decoded contents
     * @param closed whether the closing quote was found (strings cannot span lines)
     * @param quoted false for a bare word written where a key belongs ({@code {type: 1}})
     */
    record StringNode(int start, int end, String value, boolean closed, boolean quoted) implements JsonNode {

        /** Offset of the first character of the contents. */
        public int contentStart() {
            return quoted ? start + 1 : start;
        }
    }

    record NumberNode(int start, int end) implements JsonNode {
    }

    /** {@code true}, {@code false}, {@code null}, or a bare word where a value belongs (an error, kept for completion). */
    record LiteralNode(int start, int end, String text) implements JsonNode {

        public boolean isKeyword() {
            return text.equals("true") || text.equals("false") || text.equals("null");
        }
    }
}
