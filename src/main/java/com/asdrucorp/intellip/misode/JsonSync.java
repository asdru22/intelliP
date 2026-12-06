package com.asdrucorp.intellip.misode;

import com.google.gson.JsonElement;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import com.google.gson.Strictness;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;

import java.io.IOException;
import java.io.StringReader;
import java.util.Optional;

/**
 * Helpers for keeping two copies of one JSON document in step when each side formats it its own way: compare what the
 * text means rather than how it is written, and turn a new text into the smallest edit of the old one.
 */
public final class JsonSync {

    /** Replace {@code [start, end)} of the old text with {@code replacement} to get the new text. */
    public record TextEdit(int start, int end, String replacement) {
    }

    private JsonSync() {
    }

    /**
     * The value of {@code text} if it is one strict JSON value and nothing else; empty for blank or invalid text.
     * Values compare by meaning: key order, whitespace and {@code 1} vs {@code 1.0} do not matter.
     */
    public static Optional<JsonElement> parse(String text) {
        if (text == null || text.isBlank()) {
            return Optional.empty();
        }
        try (JsonReader reader = new JsonReader(new StringReader(text))) {
            reader.setStrictness(Strictness.STRICT);
            JsonElement value = JsonParser.parseReader(reader);
            return reader.peek() == JsonToken.END_DOCUMENT ? Optional.of(value) : Optional.empty();
        } catch (JsonParseException | IOException | IllegalStateException e) {
            return Optional.empty();
        }
    }

    /** The edit that turns {@code from} into {@code to}: everything between their common prefix and suffix. */
    public static Optional<TextEdit> edit(String from, String to) {
        if (from.equals(to)) {
            return Optional.empty();
        }
        int max = Math.min(from.length(), to.length());
        int prefix = 0;
        while (prefix < max && from.charAt(prefix) == to.charAt(prefix)) {
            prefix++;
        }
        if (prefix > 0 && Character.isHighSurrogate(from.charAt(prefix - 1))) {
            prefix--;
        }
        int suffix = 0;
        while (suffix < max - prefix
                && from.charAt(from.length() - 1 - suffix) == to.charAt(to.length() - 1 - suffix)) {
            suffix++;
        }
        if (suffix > 0 && Character.isLowSurrogate(from.charAt(from.length() - suffix))) {
            suffix--;
        }
        return Optional.of(new TextEdit(prefix, from.length() - suffix, to.substring(prefix, to.length() - suffix)));
    }
}
