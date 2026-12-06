package com.asdrucorp.intellip.language.lang;

import com.asdrucorp.intellip.language.json.JsonDocument;
import com.asdrucorp.intellip.language.json.JsonNode;
import com.asdrucorp.intellip.language.json.JsonNode.Member;
import com.asdrucorp.intellip.language.json.JsonNode.ObjectNode;
import com.asdrucorp.intellip.language.json.JsonNode.StringNode;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The text of one language file: a flat JSON object of translation keys to strings. Edits ({@link #with}) change as
 * little of the text as they can, so its formatting, key order and the rest of the file stay as written.
 *
 * @param text    the file's text
 * @param entries the translations in file order (for a key written twice, the last value, like the game reads it)
 * @param valid   whether the text is a well-formed JSON object (or blank), which {@link #with} needs
 */
public record LangDocument(String text, Map<String, String> entries, boolean valid) {

    private static final Gson GSON = new GsonBuilder().disableHtmlEscaping().create();
    private static final String INDENT = "  ";

    public static LangDocument parse(String text) {
        JsonDocument json = JsonDocument.parse(text);
        Map<String, String> entries = new LinkedHashMap<>();
        if (json.root() instanceof ObjectNode object) {
            for (Member member : object.members()) {
                if (member.value() instanceof StringNode value && value.closed()) {
                    entries.remove(member.key().value());
                    entries.put(member.key().value(), value.value());
                }
            }
        }
        boolean valid = json.problems().isEmpty()
                && (json.root() == null || json.root() instanceof ObjectNode object && object.closed());
        return new LangDocument(text, Collections.unmodifiableMap(entries), valid);
    }

    /**
     * The text with {@code key} set to {@code value}: an existing value is replaced in place, a new key goes after the
     * last one, indented like it.
     *
     * @throws IllegalStateException if the text is not {@link #valid}
     */
    public String with(String key, String value) {
        if (!valid) {
            throw new IllegalStateException("the file is not a valid JSON object");
        }
        String quoted = GSON.toJson(value);
        String entry = GSON.toJson(key) + ": " + quoted;
        JsonNode root = JsonDocument.parse(text).root();
        if (!(root instanceof ObjectNode object)) {
            return "{\n" + INDENT + entry + "\n}\n";
        }
        Member existing = null;
        for (Member member : object.members()) {
            if (member.key().value().equals(key)) {
                existing = member;
            }
        }
        if (existing != null) {
            return replace(existing.value().start(), existing.value().end(), quoted);
        }
        if (object.members().isEmpty()) {
            String indent = indentOf(object.start());
            return replace(object.start() + 1, object.end() - 1, "\n" + indent + INDENT + entry + "\n" + indent);
        }
        Member last = object.members().getLast();
        int keyLine = lineStart(last.key().start());
        if (keyLine == lineStart(object.start())) {
            // A one-line object stays on one line.
            return replace(last.value().end(), last.value().end(), ", " + entry);
        }
        return replace(last.value().end(), last.value().end(), ",\n" + indentOf(last.key().start()) + entry);
    }

    /** The 1-based line {@code key} is written on (its last entry, the one the game reads), or 0 if it is not there. */
    public int lineOf(String key) {
        if (!(JsonDocument.parse(text).root() instanceof ObjectNode object)) {
            return 0;
        }
        int offset = -1;
        for (Member member : object.members()) {
            if (member.key().value().equals(key)) {
                offset = member.key().start();
            }
        }
        return offset < 0 ? 0 : (int) text.substring(0, offset).chars().filter(c -> c == '\n').count() + 1;
    }

    /**
     * What a missing translation of {@code key} could read, from its last part: {@code item.demo.ruby_ore} → "Ruby Ore".
     */
    public static String suggestValue(String key) {
        String last = key.substring(key.lastIndexOf('.') + 1);
        StringBuilder value = new StringBuilder();
        for (String word : last.split("[_\\-\\s]+")) {
            if (!word.isEmpty()) {
                value.append(value.isEmpty() ? "" : " ").append(Character.toUpperCase(word.charAt(0)))
                        .append(word.substring(1));
            }
        }
        return value.toString();
    }

    private String replace(int start, int end, String replacement) {
        return text.substring(0, start) + replacement + text.substring(end);
    }

    private int lineStart(int offset) {
        return text.lastIndexOf('\n', offset - 1) + 1;
    }

    /** The whitespace that starts the line holding {@code offset}. */
    private String indentOf(int offset) {
        int start = lineStart(offset);
        int end = start;
        while (end < offset && (text.charAt(end) == ' ' || text.charAt(end) == '\t')) {
            end++;
        }
        return text.substring(start, end);
    }
}
