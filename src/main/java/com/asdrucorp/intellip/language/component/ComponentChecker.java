package com.asdrucorp.intellip.language.component;

import com.asdrucorp.intellip.language.Typos;
import com.asdrucorp.intellip.language.json.CodecType;
import com.asdrucorp.intellip.language.json.Shape;
import com.asdrucorp.intellip.language.snbt.SnbtNode;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Checks a parsed SNBT value against what the game's text component codec accepts ({@link ComponentInfo}), so
 * {@code tellraw @a {"tesdaxt": adsa}} is flagged the way the game would reject it.
 *
 * <p>What is an error and what a warning follows the game, which reads components with record codecs that ignore keys
 * they do not know: a key nobody reads is only a warning (a typo that silently does nothing), while a component with no
 * content, a wrong content {@code type}, a missing required field or an action the game does not have is rejected.
 * Only what the codecs state for certain is checked: nested objects whose codec this could not read completely
 * ({@code player} of an object component, {@code components} of a shown item) are left alone.
 */
public final class ComponentChecker {

    /** A problem covering {@code [start, end)} of the checked text; {@code error} when the game would reject it. */
    public record Problem(int start, int end, String message, boolean error) {
    }

    private static final String NAMESPACE = "minecraft:";

    private final ComponentInfo info;
    private final Set<String> allKeys = new LinkedHashSet<>();

    public ComponentChecker(ComponentInfo info) {
        this.info = info;
        allKeys.add(info.typeKey());
        info.contents().values().forEach(content -> allKeys.addAll(content.fields().keySet()));
        allKeys.addAll(info.shared().fields().keySet());
        allKeys.addAll(info.style().fields().keySet());
    }

    /** What components are checked against. */
    public ComponentInfo info() {
        return info;
    }

    /** Whether there is anything to check against. */
    public boolean isEmpty() {
        return info.isEmpty();
    }

    /** Checks a {@code component} argument or a component inside another. */
    public List<Problem> component(SnbtNode node) {
        List<Problem> problems = new ArrayList<>();
        if (!info.isEmpty() && node != null) {
            component(node, problems);
        }
        return problems;
    }

    /** Checks a {@code style} argument: an object of style fields. */
    public List<Problem> style(SnbtNode node) {
        List<Problem> problems = new ArrayList<>();
        if (!info.isEmpty() && node instanceof SnbtNode.Compound compound) {
            fields(compound, info.style(), problems);
        }
        return problems;
    }

    private void component(SnbtNode node, List<Problem> problems) {
        switch (node) {
            case SnbtNode.ListNode list -> list.elements().forEach(element -> component(element, problems));
            case SnbtNode.Compound compound -> object(compound, problems);
            default -> {
            }
        }
    }

    private void object(SnbtNode.Compound compound, List<Problem> problems) {
        Set<String> present = new LinkedHashSet<>();
        compound.entries().forEach(entry -> present.add(entry.key()));
        boolean hasContent = content(compound, present, problems);
        boolean misspelled = false;
        for (SnbtNode.Entry entry : compound.entries()) {
            if (!allKeys.contains(entry.key())) {
                // with no content the unknown key is the likely cause: the game rejects the whole component
                String message = unknown(entry.key(), allKeys, hasContent ? null : "a text component needs one of "
                        + String.join(", ", contentKeys()));
                problems.add(new Problem(entry.keyStart(), entry.keyEnd(), message, !hasContent));
                misspelled = true;
            }
        }
        if (!hasContent && !misspelled) {
            problems.add(new Problem(compound.start(), compound.end(),
                    "Not a text component: it needs one of " + String.join(", ", contentKeys()), true));
        }
        for (SnbtNode.Entry entry : compound.entries()) {
            if (entry.value() == null) {
                continue;
            }
            CodecType field = fieldType(entry.key());
            if (field != null) {
                value(entry.key(), entry.value(), field, problems);
            }
        }
    }

    /**
     * Which kind of content the object has, by its {@code type} or by the fields it has. Complains about a wrong type
     * itself; returns false when no content fits (the caller says so).
     */
    private boolean content(SnbtNode.Compound compound, Set<String> present, List<Problem> problems) {
        SnbtNode.Entry typeEntry = compound.entry(info.typeKey());
        if (typeEntry != null && typeEntry.value() instanceof SnbtNode.Text type) {
            String name = type.value().startsWith(NAMESPACE) ? type.value().substring(NAMESPACE.length()) : type.value();
            CodecType.Record content = info.contents().get(name);
            if (content == null) {
                problems.add(new Problem(type.start(), type.end(), unknownType(type.value()), true));
            } else {
                for (String required : content.required()) {
                    if (!present.contains(required)) {
                        problems.add(new Problem(compound.start(), compound.end(),
                                "A '" + name + "' text component needs '" + required + "'", true));
                        break;
                    }
                }
            }
            return true;
        }
        for (Map.Entry<String, CodecType.Record> content : info.contents().entrySet()) {
            if (fits(content.getKey(), content.getValue(), present)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Whether an object with the {@code present} keys can be this content: it has every required field and, when the
     * content requires none (its fields come from a matcher that picks a kind: {@code atlas}, {@code player}), at least
     * one field no other content has.
     */
    private boolean fits(String name, CodecType.Record content, Set<String> present) {
        List<String> required = content.required();
        if (!required.isEmpty()) {
            return present.containsAll(required);
        }
        return content.fields().keySet().stream().anyMatch(field -> present.contains(field) && uniqueTo(name, field));
    }

    private boolean uniqueTo(String name, String field) {
        return info.contents().entrySet().stream()
                .noneMatch(other -> !other.getKey().equals(name) && other.getValue().fields().containsKey(field));
    }

    /** What an object must have to be a component, one entry per content type: its first required field. */
    private List<String> contentKeys() {
        List<String> keys = new ArrayList<>();
        info.contents().forEach((name, content) -> {
            List<String> required = content.required();
            if (!required.isEmpty()) {
                keys.add(required.getFirst());
            } else {
                String unique = content.fields().keySet().stream().filter(field -> uniqueTo(name, field))
                        .reduce((a, b) -> a + "/" + b).orElse(name);
                keys.add(unique);
            }
        });
        return keys;
    }

    /** What a key of a component holds, from the content, shared or style fields; null for the type and unknown keys. */
    private CodecType fieldType(String key) {
        CodecType shared = info.shared().fields().get(key);
        if (shared != null) {
            return shared;
        }
        CodecType style = info.style().fields().get(key);
        if (style != null) {
            return style;
        }
        CodecType found = null;
        for (CodecType.Record content : info.contents().values()) {
            CodecType type = content.fields().get(key);
            if (type != null) {
                // the same name in two kinds (fallback) is the same kind of value in each; if not, say nothing
                found = found == null || found.equals(type) ? type : CodecType.UNKNOWN;
            }
        }
        return found;
    }

    /** The keys of an object of one record, all of which the codec reads. */
    private void fields(SnbtNode.Compound compound, CodecType.Record record, List<Problem> problems) {
        for (SnbtNode.Entry entry : compound.entries()) {
            if (!record.fields().containsKey(entry.key())) {
                problems.add(new Problem(entry.keyStart(), entry.keyEnd(),
                        unknown(entry.key(), record.fields().keySet(), null), false));
            } else if (entry.value() != null && record.fields().containsKey(entry.key())) {
                value(entry.key(), entry.value(), record.fields().get(entry.key()), problems);
            }
        }
    }

    /** Checks the value of one field against what its codec reads. */
    private void value(String key, SnbtNode value, CodecType type, List<Problem> problems) {
        switch (type) {
            case CodecType.Text _ -> component(value, problems);
            case CodecType.ListOf(CodecType element) -> {
                if (element instanceof CodecType.Text && value instanceof SnbtNode.ListNode list) {
                    list.elements().forEach(item -> component(item, problems));
                }
            }
            case CodecType.Plain plain -> {
                if (plain.types() == Shape.BOOLEAN && !isBoolean(value)) {
                    problems.add(new Problem(value.start(), value.end(), "Expected true or false for '" + key + "'", true));
                }
            }
            case CodecType.Dispatch _ -> {
                ComponentInfo.Tagged tagged = info.tagged().get(key);
                if (tagged != null) {
                    tagged(key, tagged, value, problems);
                }
            }
            default -> {
            }
        }
    }

    private static boolean isBoolean(SnbtNode value) {
        return value instanceof SnbtNode.Bool || value instanceof SnbtNode.Number;
    }

    /** {@code click_event} / {@code hover_event}: an object whose {@code action} says which fields it has. */
    private void tagged(String key, ComponentInfo.Tagged tagged, SnbtNode value, List<Problem> problems) {
        if (!(value instanceof SnbtNode.Compound compound)) {
            if (value instanceof SnbtNode.Text || value instanceof SnbtNode.ListNode || value instanceof SnbtNode.Number
                    || value instanceof SnbtNode.Bool) {
                problems.add(new Problem(value.start(), value.end(),
                        "Expected an object with '" + tagged.key() + "' for '" + key + "'", true));
            }
            return;
        }
        SnbtNode.Entry action = compound.entry(tagged.key());
        if (action == null) {
            problems.add(new Problem(compound.start(), compound.end(),
                    "'" + key + "' needs an '" + tagged.key() + "': " + String.join(", ", tagged.types()), true));
            return;
        }
        if (!(action.value() instanceof SnbtNode.Text name)) {
            return;
        }
        if (!tagged.types().contains(name.value())) {
            StringBuilder message = new StringBuilder("Unknown ").append(tagged.key()).append(" '").append(name.value())
                    .append("'");
            Typos.closest(name.value(), tagged.types()).ifPresentOrElse(
                    best -> message.append(", did you mean '").append(best).append("'?"),
                    () -> message.append(", expected one of: ").append(String.join(", ", tagged.types())));
            problems.add(new Problem(name.start(), name.end(), message.toString(), true));
            return;
        }
        CodecType.Record variant = tagged.variants().get(name.value());
        if (variant == null) {
            return;
        }
        for (String required : variant.required()) {
            if (compound.entry(required) == null) {
                problems.add(new Problem(compound.start(), compound.end(),
                        "'" + name.value() + "' needs '" + required + "'", true));
                break;
            }
        }
        Set<String> known = new LinkedHashSet<>(variant.fields().keySet());
        known.add(tagged.key());
        for (SnbtNode.Entry entry : compound.entries()) {
            if (!known.contains(entry.key())) {
                problems.add(new Problem(entry.keyStart(), entry.keyEnd(), unknown(entry.key(), known, null), false));
            } else if (entry.value() != null && variant.fields().get(entry.key()) instanceof CodecType.Text) {
                component(entry.value(), problems);
            }
        }
    }

    /** @param rejected why the game rejects the object, when it does; null when it just ignores the key */
    private static String unknown(String key, Set<String> known, String rejected) {
        StringBuilder message = new StringBuilder("Unknown key '").append(key).append("': ")
                .append(rejected == null ? "the game ignores it" : rejected);
        Typos.closest(key, List.copyOf(known)).ifPresent(best -> message.append(", did you mean '").append(best).append("'?"));
        return message.toString();
    }

    private String unknownType(String type) {
        StringBuilder message = new StringBuilder("Unknown text component type '").append(type).append("'");
        Typos.closest(type, List.copyOf(info.contents().keySet())).ifPresentOrElse(
                best -> message.append(", did you mean '").append(best).append("'?"),
                () -> message.append(", expected one of: ").append(String.join(", ", info.contents().keySet())));
        return message.toString();
    }
}
