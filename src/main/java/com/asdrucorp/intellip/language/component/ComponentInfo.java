package com.asdrucorp.intellip.language.component;

import com.asdrucorp.intellip.language.RegistryData;
import com.asdrucorp.intellip.language.json.CodecType;
import com.asdrucorp.intellip.language.json.Shape;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * What the game's text component codec accepts, read from the server jar
 * ({@link com.asdrucorp.intellip.language.bytecode.GameComponents}): the kinds of content a component can have
 * ({@code text}, {@code translatable}, {@code score} …) with their fields, the fields every component shares
 * ({@code extra}), the style fields ({@code color}, {@code bold}, {@code click_event} …) and, for the style fields that
 * name their own type ({@code click_event}, {@code hover_event}), the fields of each action. Empty when the jar could not
 * be read; then components are not checked.
 *
 * @param typeKey  the key a component names its content type with ({@code type})
 * @param contents the fields of each content type, by type id ({@code text}, {@code translatable} …)
 * @param shared   the fields of every component whatever its content ({@code extra})
 * @param style    the style fields, which also make up a {@code style} argument
 * @param tagged   for style fields whose object names its type ({@code click_event}): that key and each type's fields
 * @param items    what each item data component reads ({@code custom_name}, {@code lore} …), by name without namespace, as far
 *                 as the game's {@code DataComponents} could be read; components whose codec is unknown are left out
 */
public record ComponentInfo(String typeKey, Map<String, CodecType.Record> contents, CodecType.Record shared,
                            CodecType.Record style, Map<String, Tagged> tagged,
                            Map<String, CodecType> items) {

    public static final ComponentInfo EMPTY = new ComponentInfo("type", Map.of(), new CodecType.Record("shared"),
            new CodecType.Record("style"), Map.of(), Map.of());

    public ComponentInfo(String typeKey, Map<String, CodecType.Record> contents, CodecType.Record shared,
                         CodecType.Record style, Map<String, Tagged> tagged) {
        this(typeKey, contents, shared, style, tagged, Map.of());
    }

    public ComponentInfo {
        contents = Collections.unmodifiableMap(new LinkedHashMap<>(contents));
        tagged = Map.copyOf(tagged);
        items = Collections.unmodifiableMap(new LinkedHashMap<>(items));
    }

    /** The same with the item components {@code items}. */
    public ComponentInfo withItems(Map<String, CodecType> items) {
        return new ComponentInfo(typeKey, contents, shared, style, tagged, items);
    }

    /**
     * An object that names its type with {@code key} ({@code "action": "open_url"}) and has fields of that type.
     *
     * @param types    every type the game knows, in order
     * @param variants the fields of the types whose codec could be read; the others are not checked
     */
    public record Tagged(String key, List<String> types, Map<String, CodecType.Record> variants) {

        public Tagged {
            types = List.copyOf(types);
            variants = Map.copyOf(variants);
        }
    }

    /** The id mapper table of the kinds of content, as JSON schemas name it ({@code mapper:…}, like the client's). */
    public static final String CONTENT_TABLE = CodecType.TEXT_TABLE;

    /**
     * What JSON schemas need to read text components where a codec reads one ({@link CodecType#TEXT}).
     *
     * @param text     what a text component is: a string, a list of components, or an object dispatching on its content
     *                 type over {@link #CONTENT_TABLE}
     * @param variants the variant tables: each kind of content (its fields, the shared and the style fields), and the
     *                 actions of each event field ({@code mapper:text_component/click_event}), by table then normalized
     *                 type id ({@code minecraft:run_command})
     */
    public record JsonCodecs(CodecType text, Map<String, Map<String, CodecType>> variants) {
    }

    /** These codecs for JSON schemas; null when nothing was read. */
    public JsonCodecs jsonCodecs() {
        if (isEmpty()) {
            return null;
        }
        Map<String, Map<String, CodecType>> variants = new LinkedHashMap<>();
        CodecType.Record styleFields = new CodecType.Record("style");
        style.fields().forEach((key, type) -> {
            Tagged event = tagged.get(key);
            if (event == null) {
                styleFields.fields().put(key, type);
                return;
            }
            String table = CONTENT_TABLE + "/" + key;
            Map<String, CodecType> actions = new LinkedHashMap<>();
            event.variants().forEach((action, fields) -> {
                CodecType.Record record = new CodecType.Record(table + "/" + action);
                record.fields().put(event.key(), CodecType.Plain.names(event.types()));
                record.fields().putAll(fields.fields());
                record.optional().addAll(fields.optional());
                actions.put(RegistryData.normalize(action), record);
            });
            variants.put(table, actions);
            styleFields.fields().put(key, new CodecType.Dispatch(event.key(),
                    new CodecType.Union(List.of(new CodecType.Ref(table, false), CodecType.Plain.names(event.types())))));
        });
        styleFields.optional().addAll(styleFields.fields().keySet());
        Map<String, CodecType> kinds = new LinkedHashMap<>();
        contents.forEach((name, content) -> {
            CodecType.Record record = new CodecType.Record(CONTENT_TABLE + "/" + name);
            record.fields().put(typeKey, CodecType.Plain.names(List.copyOf(contents.keySet())));
            record.optional().add(typeKey);
            record.fields().putAll(content.fields());
            record.optional().addAll(content.optional());
            shared.fields().forEach(record.fields()::putIfAbsent);
            record.optional().addAll(shared.optional());
            styleFields.fields().forEach(record.fields()::putIfAbsent);
            record.optional().addAll(styleFields.fields().keySet());
            kinds.put(RegistryData.normalize(name), record);
        });
        variants.put(CONTENT_TABLE, kinds);
        CodecType object = new CodecType.Dispatch(typeKey, new CodecType.Union(List.of(
                new CodecType.Ref(CONTENT_TABLE, false), CodecType.Plain.names(List.copyOf(contents.keySet())))));
        CodecType text = new CodecType.Union(List.of(new CodecType.Plain(Shape.STRING,
                false), new CodecType.ListOf(CodecType.TEXT), object));
        return new JsonCodecs(text, variants);
    }

    /** Whether nothing was read: text components then cannot be checked. */
    public boolean isEmpty() {
        return contents.isEmpty();
    }

    /**
     * The name of the kind of content an object with the {@code present} keys has: the one its {@code type} names, else
     * the first whose required fields are all there or, for a content that requires none ({@code object}), that has a
     * field of its own among them. Null when none fits yet.
     *
     * @param type what the object's {@link #typeKey} says, with or without {@code minecraft:}; null when it has none
     */
    public String contentName(Set<String> present, String type) {
        if (type != null) {
            String name = type.startsWith("minecraft:") ? type.substring("minecraft:".length()) : type;
            return contents.containsKey(name) ? name : null;
        }
        for (Map.Entry<String, CodecType.Record> content : contents.entrySet()) {
            List<String> required = content.getValue().required();
            boolean fits = required.isEmpty()
                    ? content.getValue().fields().keySet().stream()
                    .anyMatch(field -> present.contains(field) && uniqueTo(content.getKey(), field))
                    : present.containsAll(required);
            if (fits) {
                return content.getKey();
            }
        }
        return null;
    }

    /** Whether {@code field} belongs to the content {@code name} alone. */
    public boolean uniqueTo(String name, String field) {
        return contents.entrySet().stream()
                .noneMatch(other -> !other.getKey().equals(name) && other.getValue().fields().containsKey(field));
    }

    /**
     * What {@code key} of a component holds: a field every component has, a style field, a field of its content
     * {@code content} or, when that is unknown, of the only kind of content that has it (or the kind all that have it
     * agree on). Null for the type key and for keys nobody reads.
     */
    public CodecType field(String content, String key) {
        CodecType found = shared.fields().get(key);
        if (found == null) {
            found = style.fields().get(key);
        }
        if (found != null) {
            return found;
        }
        CodecType.Record own = content == null ? null : contents.get(content);
        if (own != null && own.fields().containsKey(key)) {
            return own.fields().get(key);
        }
        for (CodecType.Record record : contents.values()) {
            CodecType type = record.fields().get(key);
            if (type != null) {
                found = found == null || found.equals(type) ? type : CodecType.UNKNOWN;
            }
        }
        return found;
    }
}
