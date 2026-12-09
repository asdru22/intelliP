package com.asdrucorp.intellip.language.sounds;

import com.asdrucorp.intellip.language.json.JsonDocument;
import com.asdrucorp.intellip.language.json.JsonNode.ArrayNode;
import com.asdrucorp.intellip.language.json.JsonNode.LiteralNode;
import com.asdrucorp.intellip.language.json.JsonNode.Member;
import com.asdrucorp.intellip.language.json.JsonNode.NumberNode;
import com.asdrucorp.intellip.language.json.JsonNode.ObjectNode;
import com.asdrucorp.intellip.language.json.JsonNode.StringNode;
import com.asdrucorp.intellip.language.json.JsonNode;
import com.asdrucorp.intellip.store.Json;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * The text of one resource pack {@code sounds.json}: sound event names to their definitions. Edits ({@link #with},
 * {@link #without}) rewrite only the event they touch, indented like the file, so the rest of the text stays as written.
 * Keys of an event the IDE does not know are kept when the event is rewritten.
 *
 * @param text   the file's text
 * @param events the events in file order (for a name written twice, the last definition, like the game reads it)
 * @param valid  whether the text is a well-formed JSON object (or blank), which the edits need
 */
public record SoundsDocument(String text, List<SoundEvent> events, boolean valid) {

    private static final String INDENT = "  ";
    private static final Set<String> KNOWN_KEYS = Set.of("replace", "subtitle", "sounds");

    public static SoundsDocument parse(String text) {
        JsonDocument json = JsonDocument.parse(text);
        Map<String, SoundEvent> events = new LinkedHashMap<>();
        if (json.root() instanceof ObjectNode object) {
            for (Member member : object.members()) {
                String name = member.key().value();
                events.remove(name);
                events.put(name, event(text, name, member.value()));
            }
        }
        boolean valid = json.problems().isEmpty()
                && (json.root() == null || json.root() instanceof ObjectNode object && object.closed());
        return new SoundsDocument(text, List.copyOf(events.values()), valid);
    }

    /** The event named {@code name}, if the file defines it. */
    public Optional<SoundEvent> event(String name) {
        return events.stream().filter(event -> event.name().equals(name)).findFirst();
    }

    private static SoundEvent event(String text, String name, JsonNode value) {
        if (!(value instanceof ObjectNode object)) {
            return new SoundEvent(name, false, null, List.of());
        }
        boolean replace = bool(object.get("replace")) == Boolean.TRUE;
        String subtitle = object.get("subtitle") instanceof StringNode string ? string.value() : null;
        List<SoundEntry> sounds = new ArrayList<>();
        if (object.get("sounds") instanceof ArrayNode array) {
            for (JsonNode item : array.items()) {
                if (item instanceof StringNode string) {
                    sounds.add(SoundEntry.of(string.value(), false));
                } else if (item instanceof ObjectNode entry) {
                    sounds.add(entry(text, entry));
                }
            }
        }
        return new SoundEvent(name, replace, subtitle, sounds);
    }

    private static SoundEntry entry(String text, ObjectNode entry) {
        String name = entry.get("name") instanceof StringNode string ? string.value() : "";
        boolean event = entry.get("type") instanceof StringNode type && type.value().equals("event");
        return new SoundEntry(name, event, number(text, entry.get("volume")), number(text, entry.get("pitch")),
                integer(text, entry.get("weight")), bool(entry.get("stream")),
                integer(text, entry.get("attenuation_distance")), bool(entry.get("preload")));
    }

    private static Boolean bool(JsonNode node) {
        if (node instanceof LiteralNode literal) {
            return switch (literal.text()) {
                case "true" -> true;
                case "false" -> false;
                default -> null;
            };
        }
        return null;
    }

    private static Double number(String text, JsonNode node) {
        if (node instanceof NumberNode(int start, int end)) {
            try {
                return Double.parseDouble(text.substring(start, end));
            } catch (NumberFormatException e) {
                return null;
            }
        }
        return null;
    }

    private static Integer integer(String text, JsonNode node) {
        Double value = number(text, node);
        return value == null ? null : (int) Math.round(value);
    }

    /**
     * The text with {@code event} written: the event named {@code original} (null for a new one) is replaced in place,
     * renamed if the names differ; an event the file does not have yet goes after the last one, indented like it.
     *
     * @throws IllegalStateException if the text is not {@link #valid}
     */
    public String with(String original, SoundEvent event) {
        requireValid();
        JsonNode root = JsonDocument.parse(text).root();
        if (!(root instanceof ObjectNode object)) {
            return """
                    {
                    %s%s
                    }
                    """.formatted(INDENT, member(event, INDENT, List.of()));
        }
        Member existing = original == null ? null : last(object, original);
        if (existing != null && existing.value() != null) {
            String indent = indentOf(existing.key().start());
            return replace(existing.key().start(), existing.value().end(),
                    member(event, indent, unknownMembers(existing.value())));
        }
        if (object.members().isEmpty()) {
            String indent = indentOf(object.start());
            return replace(object.start() + 1, object.end() - 1,
                    "\n" + indent + INDENT + member(event, indent + INDENT, List.of()) + "\n" + indent);
        }
        Member lastMember = object.members().getLast();
        int end = lastMember.value() != null ? lastMember.value().end() : lastMember.key().end();
        String indent = indentOf(lastMember.key().start());
        if (lineStart(lastMember.key().start()) == lineStart(object.start())) {
            indent = indentOf(object.start()) + INDENT;
        }
        return replace(end, end, ",\n" + indent + member(event, indent, List.of()));
    }

    /**
     * The text without the event named {@code name} (every definition of it), or the text itself if there is none.
     *
     * @throws IllegalStateException if the text is not {@link #valid}
     */
    public String without(String name) {
        requireValid();
        String current = text;
        while (true) {
            SoundsDocument document = new SoundsDocument(current, events, true);
            Optional<String> removed = document.removeFirst(name);
            if (removed.isEmpty()) {
                return current;
            }
            current = removed.get();
        }
    }

    private Optional<String> removeFirst(String name) {
        if (!(JsonDocument.parse(text).root() instanceof ObjectNode object)) {
            return Optional.empty();
        }
        List<Member> members = object.members();
        for (int i = 0; i < members.size(); i++) {
            Member member = members.get(i);
            if (!member.key().value().equals(name) || member.value() == null) {
                continue;
            }
            if (members.size() == 1) {
                return Optional.of(replace(object.start() + 1, object.end() - 1, ""));
            }
            if (i == 0) {
                // The comma after it and the line break up to the next key go with it.
                return Optional.of(replace(member.key().start(), members.get(1).key().start(), ""));
            }
            Member previous = members.get(i - 1);
            return Optional.of(replace(previous.value().end(), member.value().end(), ""));
        }
        return Optional.empty();
    }

    /** The 1-based line the event named {@code name} is written on (its last definition), or 0 if it is not there. */
    public int lineOf(String name) {
        if (!(JsonDocument.parse(text).root() instanceof ObjectNode object)) {
            return 0;
        }
        Member member = last(object, name);
        return member == null ? 0 : (int) text.substring(0, member.key().start()).chars().filter(c -> c == '\n').count() + 1;
    }

    /** How {@code event} is written as a member of the file's object, its key at {@code indent}. */
    public static String format(SoundEvent event, String indent) {
        return member(event, indent, List.of());
    }

    private static String member(SoundEvent event, String indent, List<String> unknown) {
        String inner = indent + INDENT;
        List<String> lines = new ArrayList<>();
        if (event.replace()) {
            lines.add("\"replace\": true");
        }
        if (event.sounds().isEmpty()) {
            lines.add("\"sounds\": []");
        } else {
            StringBuilder sounds = new StringBuilder("\"sounds\": [");
            for (int i = 0; i < event.sounds().size(); i++) {
                sounds.append(i == 0 ? "\n" : ",\n").append(inner).append(INDENT).append(entry(event.sounds().get(i)));
            }
            sounds.append("\n").append(inner).append("]");
            lines.add(sounds.toString());
        }
        if (event.subtitle() != null) {
            lines.add("\"subtitle\": " + Json.COMPACT.toJson(event.subtitle()));
        }
        lines.addAll(unknown);
        StringBuilder out = new StringBuilder(Json.COMPACT.toJson(event.name())).append(": {");
        for (int i = 0; i < lines.size(); i++) {
            out.append(i == 0 ? "\n" : ",\n").append(inner).append(lines.get(i));
        }
        return out.append("\n").append(indent).append("}").toString();
    }

    /** One element of a {@code sounds} list: a plain string when nothing but a file's name is set, else one line. */
    public static String entry(SoundEntry sound) {
        if (sound.plain()) {
            return Json.COMPACT.toJson(sound.name());
        }
        List<String> fields = new ArrayList<>();
        fields.add("\"name\": " + Json.COMPACT.toJson(sound.name()));
        if (sound.event()) {
            fields.add("\"type\": \"event\"");
        }
        if (sound.volume() != null) {
            fields.add("\"volume\": " + decimal(sound.volume()));
        }
        if (sound.pitch() != null) {
            fields.add("\"pitch\": " + decimal(sound.pitch()));
        }
        if (sound.weight() != null) {
            fields.add("\"weight\": " + sound.weight());
        }
        if (sound.stream() != null) {
            fields.add("\"stream\": " + sound.stream());
        }
        if (sound.attenuationDistance() != null) {
            fields.add("\"attenuation_distance\": " + sound.attenuationDistance());
        }
        if (sound.preload() != null) {
            fields.add("\"preload\": " + sound.preload());
        }
        return "{" + String.join(", ", fields) + "}";
    }

    /** {@code 1.0} → {@code 1}, {@code 0.80} → {@code 0.8}. */
    static String decimal(double value) {
        if (Double.isNaN(value) || Double.isInfinite(value)) {
            return "0";
        }
        return new BigDecimal(Double.toString(value)).stripTrailingZeros().toPlainString();
    }

    /** The members of an event's object the IDE does not edit, as written. */
    private List<String> unknownMembers(JsonNode value) {
        List<String> unknown = new ArrayList<>();
        if (value instanceof ObjectNode object) {
            for (Member member : object.members()) {
                if (!KNOWN_KEYS.contains(member.key().value()) && member.value() != null) {
                    unknown.add(text.substring(member.key().start(), member.value().end()));
                }
            }
        }
        return unknown;
    }

    private static Member last(ObjectNode object, String name) {
        Member found = null;
        for (Member member : object.members()) {
            if (member.key().value().equals(name)) {
                found = member;
            }
        }
        return found;
    }

    private void requireValid() {
        if (!valid) {
            throw new IllegalStateException("the file is not a valid JSON object");
        }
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
