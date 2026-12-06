package com.asdrucorp.intellip.language.nbt;

import com.asdrucorp.intellip.language.component.ComponentChecker;
import com.asdrucorp.intellip.language.snbt.SnbtCursor;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Completion of NBT keys and values from what the game reads ({@link NbtType}), inside SNBT ({@code {NoAI:1b, He|}})
 * and inside NBT paths ({@code Inventory[0].comp|}), and the check of the keys a path names. Text is read up to the
 * caret only, so it may be unfinished: unclosed brackets and strings are expected.
 */
public final class NbtCompletion {

    private static final int MAX_DEPTH = 32;

    /** One suggestion: the text to insert and what it is ({@code boolean}, {@code compound} …). */
    public record Item(String text, String detail) {
    }

    /** What to suggest: {@code items} replace the text from {@code start} (an offset into the text given) to its end. */
    public record Suggestions(int start, List<Item> items) {

        public static final Suggestions NONE = new Suggestions(0, List.of());
    }

    /** One step down from a compound: a key ({@code key} non-null) or into a list's elements. */
    record Step(String key, String id) {
    }

    private NbtCompletion() {
    }

    // --- SNBT ----------------------------------------------------------------------------------------------------------

    /**
     * What to suggest at the end of {@code text}, unfinished SNBT read as {@code root}: in a compound before a {@code :}
     * the keys not written yet, after one a value of that key's type.
     */
    public static Suggestions snbt(String text, NbtType root, NbtSchemas schemas) {
        return snbt(text, root, schemas, null);
    }

    /**
     * Like {@link #snbt(String, NbtType, NbtSchemas)}; where the game reads a text component ({@code CustomName}), the
     * text from that value on is completed by {@code text} (null: nothing is completed there).
     */
    public static Suggestions snbt(String text, NbtType root, NbtSchemas schemas,
                                   java.util.function.Function<String, Suggestions> textCompletion) {
        return snbt(text, root, schemas, textCompletion, kind -> List.of());
    }

    /**
     * Like {@link #snbt(String, NbtType, NbtSchemas, java.util.function.Function)}; where the game reads an id of a
     * registry or data pack kind ({@code DeathLootTable}, an item's {@code id}), {@code ids} gives the ids to offer.
     */
    public static Suggestions snbt(String text, NbtType root, NbtSchemas schemas,
                                   java.util.function.Function<String, Suggestions> textCompletion,
                                   java.util.function.Function<String, List<String>> ids) {
        SnbtCursor cursor = SnbtCursor.at(text);
        SnbtCursor.Frame top = cursor.top();
        if (top == null) {
            return Suggestions.NONE;
        }
        List<SnbtCursor.Frame> frames = cursor.frames();
        NbtType container = root;
        for (int i = 1; i < frames.size() && container != null; i++) {
            if (container instanceof NbtType.Text) {
                return text(text, frames.get(i - 1).start(), textCompletion);
            }
            SnbtCursor.Frame parent = frames.get(i - 1);
            Step step = parent.compound() ? new Step(frames.get(i).keyIn(), parent.values().get("id")) : new Step(null, null);
            container = navigate(container, List.of(step), schemas);
        }
        if (container instanceof NbtType.Text) {
            return text(text, top.start(), textCompletion);
        }
        String id = top.values().get("id");
        int start = cursor.tokenStart();
        if (top.compound() && !top.afterColon()) {
            if (!(resolve(container, id, schemas) instanceof NbtType.Compound compound)) {
                return Suggestions.NONE;
            }
            Set<String> present = new HashSet<>(top.keys());
            if (cursor.token() != null) {
                present.remove(cursor.token());
            }
            List<Item> items = new ArrayList<>();
            compound.fields().forEach((key, type) -> {
                if (!present.contains(key) && !compound.isWriteOnly(key)) {
                    items.add(new Item(quoteKey(key), type.describe()));
                }
            });
            return new Suggestions(start, items);
        }
        NbtType value = top.compound() ? field(resolve(container, id, schemas), top.key())
                : elementOf(container);
        if (value instanceof NbtType.Text) {
            return text(text, start, textCompletion);
        }
        return new Suggestions(start, values(value, ids));
    }

    /** The completion of the text component that starts at {@code from}, as offsets into the whole text. */
    private static Suggestions text(String text, int from, java.util.function.Function<String, Suggestions> textCompletion) {
        if (textCompletion == null) {
            return Suggestions.NONE;
        }
        Suggestions found = textCompletion.apply(text.substring(from));
        return new Suggestions(from + found.start(), found.items());
    }

    private static List<Item> values(NbtType type, java.util.function.Function<String, List<String>> ids) {
        return switch (type) {
            case NbtType.OneOf(List<NbtType> forms) -> forms.stream().flatMap(form -> values(form, ids).stream())
                    .distinct().toList();
            case NbtType.Ref(String registry) ->
                    ids.apply(registry).stream().map(id -> new Item(quoteKey(id), type.describe())).toList();
            case NbtType.Scalar(NbtType.Kind kind, boolean _) when kind == NbtType.Kind.BOOLEAN ->
                    List.of(new Item("true", "boolean"), new Item("false", "boolean"));
            case NbtType.Compound _, NbtType.MapOf _ -> List.of(new Item("{", "compound"));
            case NbtType.ListOf _ -> List.of(new Item("[", "list"));
            case null, default -> List.of();
        };
    }

    // --- paths ---------------------------------------------------------------------------------------------------------

    /** A key of a path with its place in the text, or a step into a list ({@code key} null). */
    record Segment(String key, int start, int end) {
    }

    /** The segments of a path, and whether its text ends inside its last key (still being typed). */
    record ParsedPath(List<Segment> segments, boolean open) {
    }

    static ParsedPath parsePath(String text) {
        List<Segment> segments = new ArrayList<>();
        int n = text.length();
        int i = 0;
        if (i < n && text.charAt(i) == '{') {
            // a filter on the root compound, then the path goes on after a '.'
            i = skipGroup(text, i);
            if (i < n && text.charAt(i) == '.') {
                i++;
            }
        }
        boolean open = true;
        while (i < n) {
            int start = i;
            String key;
            char c = text.charAt(i);
            if (c == '"' || c == '\'') {
                int close = closingQuote(text, i);
                if (close < 0) {
                    segments.add(new Segment(unescape(text.substring(i + 1)), start, n));
                    return new ParsedPath(segments, true);
                }
                key = unescape(text.substring(i + 1, close));
                i = close + 1;
            } else {
                while (i < n && ".[]{}\"' \t".indexOf(text.charAt(i)) < 0) {
                    i++;
                }
                key = text.substring(start, i);
            }
            if (!key.isEmpty() || i < n) {
                segments.add(new Segment(key, start, i));
            }
            open = i >= n;
            while (i < n && (text.charAt(i) == '[' || text.charAt(i) == '{')) {
                boolean list = text.charAt(i) == '[';
                int groupEnd = skipGroup(text, i);
                if (list) {
                    segments.add(new Segment(null, i, Math.min(groupEnd, n)));
                }
                i = groupEnd;
            }
            if (i < n && text.charAt(i) == '.') {
                i++;
                open = true;
                if (i >= n) {
                    segments.add(new Segment("", n, n));
                }
                continue;
            }
            if (i < n) {
                // whitespace or garbage: the path ends here
                break;
            }
        }
        return new ParsedPath(segments, open);
    }

    /** The keys that can follow the path text up to the caret ({@code Inventory[0].} → the item's keys). */
    public static Suggestions path(String text, NbtType root, NbtSchemas schemas) {
        ParsedPath parsed = parsePath(text);
        List<Segment> segments = parsed.segments();
        if (!parsed.open()) {
            return Suggestions.NONE;
        }
        Segment typing = segments.isEmpty() ? new Segment("", 0, 0) : segments.getLast();
        if (typing.key() == null) {
            return Suggestions.NONE;
        }
        List<Step> steps = new ArrayList<>();
        for (Segment segment : segments.subList(0, Math.max(0, segments.size() - 1))) {
            steps.add(new Step(segment.key(), null));
        }
        if (!(resolve(navigate(root, steps, schemas), null, schemas) instanceof NbtType.Compound compound)) {
            return Suggestions.NONE;
        }
        List<Item> items = new ArrayList<>();
        compound.fields().forEach((key, type) -> items.add(new Item(quoteKey(key), type.describe())));
        return new Suggestions(typing.start(), items);
    }

    /**
     * Warnings for the keys of a path {@code root} does not read, where the compound is read completely. Offsets are
     * {@code offset} plus the place in {@code text}.
     */
    public static List<ComponentChecker.Problem> checkPath(String text, int offset, NbtType root, String owner,
                                                           NbtSchemas schemas) {
        List<ComponentChecker.Problem> problems = new ArrayList<>();
        NbtType current = root;
        for (Segment segment : parsePath(text).segments()) {
            if (segment.key() == null) {
                current = elementOf(current);
            } else if (resolve(current, null, schemas) instanceof NbtType.Compound compound) {
                if (compound.dispatch() != null && compound != root) {
                    return problems;
                }
                NbtType next = compound.field(segment.key());
                if (next == null && compound.complete() && compound.writeComplete() && !segment.key().isEmpty()) {
                    problems.add(new ComponentChecker.Problem(offset + segment.start(), offset + segment.end(),
                            NbtChecker.unknownKey(segment.key(), owner, compound), false));
                    return problems;
                }
                current = next;
            } else if (resolve(current, null, schemas) instanceof NbtType.MapOf(NbtType value)) {
                current = value;
            } else {
                return problems;
            }
            if (current == null) {
                return problems;
            }
        }
        return problems;
    }

    /**
     * The keys a path names, in order, a step into a list as {@code null}: {@code Items[0].id} → {@code Items}, null,
     * {@code id}. Filters ({@code {a:1}}) are skipped; an empty last key (text ending in {@code .}) is left out.
     */
    public static List<String> pathKeys(String text) {
        List<String> keys = new ArrayList<>();
        for (Segment segment : parsePath(text).segments()) {
            if (segment.key() == null || !segment.key().isEmpty()) {
                keys.add(segment.key());
            }
        }
        return keys;
    }

    /** What the path text names inside {@code root}: the type at its end, or null when unknown. */
    public static NbtType typeAt(String text, NbtType root, NbtSchemas schemas) {
        List<Step> steps = new ArrayList<>();
        for (Segment segment : parsePath(text).segments()) {
            steps.add(new Step(segment.key(), null));
        }
        return navigate(root, steps, schemas);
    }

    // --- shared --------------------------------------------------------------------------------------------------------

    static NbtType navigate(NbtType root, List<Step> steps, NbtSchemas schemas) {
        NbtType current = root;
        for (Step step : steps) {
            if (current == null || steps.size() > MAX_DEPTH) {
                return null;
            }
            if (step.key() == null) {
                current = elementOf(current);
            } else {
                current = field(resolve(current, step.id(), schemas), step.key());
            }
        }
        return current;
    }

    private static NbtType field(NbtType container, String key) {
        return switch (container) {
            case NbtType.Compound compound when key != null -> compound.field(key);
            case NbtType.MapOf(NbtType value) -> value;
            case null, default -> null;
        };
    }

    /** A compound keyed by its own {@code id} resolved to that id's compound; anything else as it is. */
    private static NbtType resolve(NbtType type, String id, NbtSchemas schemas) {
        NbtType form = NbtType.compoundForm(type);
        return form instanceof NbtType.Compound compound ? schemas.resolve(compound, id) : form;
    }

    /** What a list (or the list form of a {@link NbtType.OneOf}) holds; null for anything else. */
    private static NbtType elementOf(NbtType type) {
        NbtType.ListOf list = NbtType.listForm(type);
        return list == null ? null : list.element();
    }

    private static int skipGroup(String text, int open) {
        int depth = 0;
        int i = open;
        while (i < text.length()) {
            char c = text.charAt(i);
            if (c == '"' || c == '\'') {
                int close = closingQuote(text, i);
                if (close < 0) {
                    return text.length();
                }
                i = close + 1;
                continue;
            }
            if (c == '[' || c == '{') {
                depth++;
            } else if ((c == ']' || c == '}') && --depth == 0) {
                return i + 1;
            }
            i++;
        }
        return text.length();
    }

    private static int closingQuote(String text, int open) {
        char quote = text.charAt(open);
        for (int i = open + 1; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '\\') {
                i++;
            } else if (c == quote) {
                return i;
            }
        }
        return -1;
    }

    private static String unescape(String s) {
        return s.replaceAll("\\\\(.)", "$1");
    }

    private static boolean isWordChar(char c) {
        return c >= '0' && c <= '9' || c >= 'a' && c <= 'z' || c >= 'A' && c <= 'Z'
                || c == '_' || c == '-' || c == '.' || c == '+';
    }

    /** A key as it can be written: bare when it only has word characters, else quoted. */
    static String quoteKey(String key) {
        if (!key.isEmpty() && key.chars().allMatch(c -> isWordChar((char) c))) {
            return key;
        }
        return '"' + key.replace("\\", "\\\\").replace("\"", "\\\"") + '"';
    }
}
