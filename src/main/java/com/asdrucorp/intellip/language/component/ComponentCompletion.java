package com.asdrucorp.intellip.language.component;

import com.asdrucorp.intellip.language.json.CodecType;
import com.asdrucorp.intellip.language.json.Shape;
import com.asdrucorp.intellip.language.nbt.NbtCompletion;
import com.asdrucorp.intellip.language.snbt.SnbtCursor;
import com.asdrucorp.intellip.language.symbol.ProjectSymbols;
import com.asdrucorp.intellip.language.symbol.SymbolKind;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;

/**
 * Completion inside a text component or style written in SNBT ({@code tellraw @a {text:"a", click_event:{action:|}}), from
 * what the game's codec reads ({@link ComponentInfo}): the keys of the object at the caret (those of its kind of content
 * once that is known, the style keys, the fields of an event's action), and values: content types, actions, booleans,
 * names of an enum, ids of the registry a field reads ({@code show_item}'s {@code id}), the project's objectives and
 * storages, and the opening bracket of nested components, lists and objects.
 */
public final class ComponentCompletion {

    private static final int MAX_DEPTH = 32;

    /**
     * Where to look up what values a field takes.
     *
     * @param ids     the ids of a registry or data pack kind ({@code minecraft:item}, {@code minecraft:dialog})
     * @param symbols the project's objectives and storages
     */
    public record Lookup(Function<String, List<String>> ids, ProjectSymbols symbols, List<String> translations) {
    }

    /** What a position holds: a codec type and, for an object that names its action, the actions it can have. */
    private record Position(CodecType type, ComponentInfo.Tagged tagged) {
    }

    private final ComponentInfo info;

    public ComponentCompletion(ComponentInfo info) {
        this.info = info;
    }

    /**
     * What to suggest at the end of {@code text}, unfinished SNBT of a component ({@code style} false) or a style.
     * Item texts are quoted when they need to be, and start with the typed quote when the word started with one (the
     * closing quote is left to the editor).
     */
    public NbtCompletion.Suggestions complete(String text, boolean style, Lookup lookup) {
        if (info.isEmpty()) {
            return NbtCompletion.Suggestions.NONE;
        }
        SnbtCursor cursor = SnbtCursor.at(text);
        List<SnbtCursor.Frame> frames = cursor.frames();
        if (frames.isEmpty()) {
            if (text.isBlank()) {
                return new NbtCompletion.Suggestions(text.length(), style
                        ? List.of(new NbtCompletion.Item("{", "style"))
                        : List.of(new NbtCompletion.Item("{", "text component"), new NbtCompletion.Item("[", "list of text components")));
            }
            return NbtCompletion.Suggestions.NONE;
        }
        if (frames.size() > MAX_DEPTH) {
            return NbtCompletion.Suggestions.NONE;
        }
        Position position = opened(style ? info.style() : CodecType.TEXT, null, frames.getFirst().compound());
        for (int i = 1; i < frames.size() && position != null; i++) {
            SnbtCursor.Frame parent = frames.get(i - 1);
            SnbtCursor.Frame frame = frames.get(i);
            CodecType child = child(position, parent, frame.keyIn());
            position = child == null ? null : opened(child, frame.keyIn(), frame.compound());
        }
        if (position == null) {
            return NbtCompletion.Suggestions.NONE;
        }
        SnbtCursor.Frame top = frames.getLast();
        Map<String, String> items = new LinkedHashMap<>();
        if (top.compound() && !top.afterColon()) {
            Set<String> present = new HashSet<>(top.keys());
            String token = cursor.token();
            if (token != null) {
                present.remove(token);
            }
            keys(position, top).forEach((key, detail) -> {
                if (!present.contains(key)) {
                    items.put(key, detail);
                }
            });
        } else if (top.compound()) {
            values(position, top, top.key(), lookup, items);
        } else {
            CodecType element = child(position, top, null);
            if (element != null) {
                values(element, null, lookup, items);
            }
        }
        List<NbtCompletion.Item> found = new ArrayList<>();
        items.forEach((value, detail) -> found.add(new NbtCompletion.Item(quoted(value, cursor.quote()), detail)));
        return new NbtCompletion.Suggestions(cursor.tokenStart(), found);
    }

    /**
     * What a value of {@code type} opened with a bracket is ({@code compound}: {@code {}, else {@code [}); null when the
     * codec reads no such thing there. {@code key} is the field it is the value of, for events.
     */
    private Position opened(CodecType type, String key, boolean compound) {
        return switch (type) {
            case CodecType.Text _ -> new Position(CodecType.TEXT, null);
            case CodecType.Record record -> compound ? new Position(record, null) : null;
            case CodecType.ListOf list -> compound ? null : new Position(list, null);
            case CodecType.Dispatch dispatch -> {
                ComponentInfo.Tagged tagged = key == null ? null : info.tagged().get(key);
                yield compound && tagged != null ? new Position(dispatch, tagged) : null;
            }
            case CodecType.Union(List<CodecType> members) -> members.stream().map(member -> opened(member, key, compound))
                    .filter(Objects::nonNull).findFirst().orElse(null);
            default -> null;
        };
    }

    /** What the value of {@code key} in {@code frame} (or, for a list, an element: {@code key} null) holds. */
    private CodecType child(Position position, SnbtCursor.Frame frame, String key) {
        if (!frame.compound()) {
            return switch (position.type()) {
                case CodecType.Text _ -> CodecType.TEXT;
                case CodecType.ListOf(CodecType element) -> element;
                default -> null;
            };
        }
        if (key == null) {
            return null;
        }
        if (position.tagged() != null) {
            CodecType.Record variant = variant(position.tagged(), frame);
            return variant == null ? null : variant.fields().get(key);
        }
        return switch (position.type()) {
            case CodecType.Text _ -> info.field(content(frame), key);
            case CodecType.Record record -> record.fields().get(key);
            default -> null;
        };
    }

    private String content(SnbtCursor.Frame frame) {
        return info.contentName(frame.keys(), frame.values().get(info.typeKey()));
    }

    private static CodecType.Record variant(ComponentInfo.Tagged tagged, SnbtCursor.Frame frame) {
        String action = frame.values().get(tagged.key());
        return action == null ? null : tagged.variants().get(action);
    }

    /** The keys an object at {@code position} can have, with what each holds. */
    private Map<String, String> keys(Position position, SnbtCursor.Frame frame) {
        Map<String, String> keys = new LinkedHashMap<>();
        if (position.tagged() != null) {
            keys.put(position.tagged().key(), "action");
            CodecType.Record variant = variant(position.tagged(), frame);
            if (variant != null) {
                variant.fields().forEach((key, type) -> keys.put(key, describe(type)));
            }
            return keys;
        }
        switch (position.type()) {
            case CodecType.Text _ -> {
                String content = content(frame);
                if (content != null) {
                    info.contents().get(content).fields().forEach((key, type) -> keys.put(key, describe(type)));
                } else {
                    info.contents().forEach((name, record) -> record.fields().forEach((key, type) ->
                            keys.putIfAbsent(key, describe(type) + " (" + name + ")")));
                }
                info.shared().fields().forEach((key, type) -> keys.putIfAbsent(key, describe(type)));
                info.style().fields().forEach((key, type) -> keys.putIfAbsent(key, describe(type)));
                keys.putIfAbsent(info.typeKey(), "content type");
            }
            case CodecType.Record record -> record.fields().forEach((key, type) -> keys.put(key, describe(type)));
            default -> {
            }
        }
        return keys;
    }

    /** The values {@code key} of {@code frame} can have. */
    private void values(Position position, SnbtCursor.Frame frame, String key, Lookup lookup, Map<String, String> items) {
        if (key == null) {
            return;
        }
        if (position.tagged() != null && key.equals(position.tagged().key())) {
            position.tagged().types().forEach(type -> items.put(type, "action"));
            return;
        }
        if (position.type() instanceof CodecType.Text && key.equals(info.typeKey())) {
            info.contents().keySet().forEach(type -> items.put(type, "content type"));
            return;
        }
        CodecType type = child(position, frame, key);
        if (type != null) {
            values(type, key, lookup, items);
        }
    }

    private void values(CodecType type, String key, Lookup lookup, Map<String, String> items) {
        switch (type) {
            case CodecType.Text _ -> {
                items.put("{", "text component");
                items.put("[", "list of text components");
            }
            case CodecType.ListOf _ -> items.put("[", "list");
            case CodecType.Record _, CodecType.Dispatch _, CodecType.MapOf _, CodecType.KeyedMap _ -> items.put("{", "object");
            case CodecType.Union(List<CodecType> members) -> members.forEach(member -> values(member, key, lookup, items));
            case CodecType.Ref(String kind, boolean _, boolean _) -> lookup.ids().apply(kind).forEach(id -> items.put(id, kind));
            case CodecType.Plain plain when (plain.types() & Shape.BOOLEAN) != 0 -> {
                items.put("true", "boolean");
                items.put("false", "boolean");
            }
            case CodecType.Plain plain when !plain.values().isEmpty() -> plain.values().forEach(name -> items.put(name, "name"));
            case CodecType.Plain plain when (plain.types() & Shape.STRING) != 0 && key != null -> {
                if (key.equals(ComponentReferences.TRANSLATE)) {
                    lookup.translations().forEach(name -> items.put(name, "translation key"));
                }
                SymbolKind kind = ComponentReferences.namedSymbol(key);
                if (kind != null) {
                    lookup.symbols().names(kind).forEach(name -> items.put(name, kind.label()));
                }
            }
            default -> {
            }
        }
    }

    /** {@code text component}, {@code boolean}, {@code int 1..99}, {@code minecraft:item id} … */
    static String describe(CodecType type) {
        return switch (type) {
            case CodecType.Text _ -> "text component";
            case CodecType.ListOf(CodecType element) -> element instanceof CodecType.Text ? "list of text components" : "list";
            case CodecType.Record _, CodecType.MapOf _, CodecType.KeyedMap _ -> "object";
            case CodecType.Dispatch(String key, CodecType _) -> "object with " + key;
            case CodecType.Ref(String kind, boolean _, boolean _) -> kind + " id";
            case CodecType.Union(List<CodecType> members) -> members.stream().map(ComponentCompletion::describe).distinct()
                    .reduce((a, b) -> a + " | " + b).orElse("");
            case CodecType.Plain plain when !plain.values().isEmpty() -> String.join(" | ", plain.values());
            case CodecType.Plain plain when plain.range() != null -> plain.range().describe();
            case CodecType.Plain plain when (plain.types() & Shape.BOOLEAN) != 0 -> "boolean";
            case CodecType.Plain plain when (plain.types() & Shape.NUMBER) != 0 -> "number";
            case CodecType.Plain plain -> plain.identifier() ? "id" : "string";
            default -> "";
        };
    }

    /** A word as it can be written: after an opening {@code quote} as it is, else bare when it can be, else quoted. */
    private static String quoted(String word, char quote) {
        if (quote != 0) {
            return quote + word.replace("\\", "\\\\").replace(String.valueOf(quote), "\\" + quote);
        }
        if (word.equals("{") || word.equals("[") || !word.isEmpty() && word.chars().allMatch(c -> SnbtCursor.isWordChar((char) c))) {
            return word;
        }
        return '"' + word.replace("\\", "\\\\").replace("\"", "\\\"") + '"';
    }
}
