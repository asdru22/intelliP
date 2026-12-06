package com.asdrucorp.intellip.language.argument;

import com.asdrucorp.intellip.language.Typos;
import com.asdrucorp.intellip.language.component.CodecValueChecker;
import com.asdrucorp.intellip.language.component.ComponentChecker;
import com.asdrucorp.intellip.language.json.CodecType;
import com.asdrucorp.intellip.language.snbt.SnbtDocument;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The {@code [component=value, !component]} section of an item argument ({@code diamond[custom_name={text:"x"}]}):
 * completes component names and warns about what the game would ignore or reject. Names come from the registry
 * {@code minecraft:data_component_type}, text-valued components ({@code custom_name}, {@code item_name}, {@code lore}:
 * what {@code DataComponents} registers with the text component codec) are checked like a {@code tellraw} component.
 * Other values are checked for the numbers and names their codec accepts ({@code CodecValueChecker}). Everything here
 * is a warning: component codecs are read from the game's code and may miss a form, so a false error is worse
 * than a missed one.
 *
 * @param names     the registry's component names, without namespace
 * @param types     what each component reads, by name without namespace
 * @param checker   the text component checker, or null
 * @param predicate whether this is an {@code item_predicate}: it also takes {@code ~}, {@code |} and predicate names
 */
record ItemComponents(List<String> names, Map<String, CodecType> types, ComponentChecker checker, boolean predicate) {

    private static final String NAMESPACE = "minecraft:";

    ItemComponents {
        names = List.copyOf(names);
        types = Map.copyOf(types);
        checker = checker == null || checker.isEmpty() ? null : checker;
    }

    /** One entry of the section: the component's written key (after {@code !}) and its value, as offsets. */
    private record Entry(boolean removed, int keyStart, int keyEnd, int valueStart, int valueEnd) {
    }

    /** Warnings of the section {@code line[open + 1, close)}, the text between the brackets. */
    List<ComponentChecker.Problem> check(String line, int open, int close) {
        List<ComponentChecker.Problem> problems = new ArrayList<>();
        Set<String> known = new LinkedHashSet<>(names);
        for (Entry entry : entries(line, open + 1, close)) {
            String key = line.substring(entry.keyStart, entry.keyEnd);
            if (key.isEmpty()) {
                continue;
            }
            String name = key.startsWith(NAMESPACE) ? key.substring(NAMESPACE.length()) : key;
            boolean vanillaName = name.indexOf(':') < 0;
            if (!known.isEmpty() && vanillaName && !known.contains(name) && !(predicate && name.equals("count"))) {
                String hint = Typos.closest(name, names).map(near -> ", did you mean '" + near + "'?").orElse("");
                problems.add(new ComponentChecker.Problem(entry.keyStart, entry.keyEnd,
                        "Unknown item component '" + key + "'" + hint, false));
                continue;
            }
            CodecType type = types.get(name);
            if (type == null || entry.removed || entry.valueStart < 0) {
                continue;
            }
            if (!isText(type)) {
                // numbers and names the component's codec rejects (max_stack_size=100, rarity=legendary)
                SnbtDocument document = SnbtDocument.parse(line, entry.valueStart, entry.valueEnd);
                if (document.firstProblem() == null && document.root() != null) {
                    problems.addAll(CodecValueChecker.check(document.root(), type));
                }
                continue;
            }
            if (checker == null) {
                continue;
            }
            SnbtDocument document = SnbtDocument.parse(line, entry.valueStart, entry.valueEnd);
            if (document.firstProblem() != null || document.root() == null) {
                continue;
            }
            for (ComponentChecker.Problem problem : checker.component(document.root())) {
                problems.add(new ComponentChecker.Problem(problem.start(), problem.end(), problem.message(), false));
            }
        }
        return problems;
    }

    private static boolean isText(CodecType type) {
        return type instanceof CodecType.Text
                || type instanceof CodecType.ListOf(CodecType.Text _);
    }

    /** The names left to complete after the text {@code typed} of an unfinished section, or none when a value is typed. */
    List<String> suggestNames(String typed, int bracket) {
        int segment = bracket + 1;
        int depth = 0;
        char quote = 0;
        Set<String> present = new LinkedHashSet<>();
        for (int i = bracket + 1; i < typed.length(); i++) {
            char c = typed.charAt(i);
            if (quote != 0) {
                if (c == '\\') {
                    i++;
                } else if (c == quote) {
                    quote = 0;
                }
            } else if (c == '"' || c == '\'') {
                quote = c;
            } else if (c == '{' || c == '[' || c == '(') {
                depth++;
            } else if (c == '}' || c == ']' || c == ')') {
                depth--;
            } else if (depth == 0 && (c == ',' || (predicate && c == '|'))) {
                present.add(keyOf(typed.substring(segment, i)));
                segment = i + 1;
            }
        }
        String current = typed.substring(segment);
        if (depth != 0 || quote != 0 || current.indexOf('=') >= 0 || current.indexOf('~') >= 0) {
            return List.of();
        }
        String prefix = current.stripLeading().startsWith("!") ? "!" : "";
        List<String> result = new ArrayList<>();
        for (String name : names) {
            if (!present.contains(name)) {
                result.add(prefix + name + (prefix.isEmpty() ? "=" : ""));
            }
        }
        return result;
    }

    /**
     * Where the value being written starts in {@code typed} (an unfinished section opened at {@code bracket}) when it is
     * the value of a component that reads text ({@code custom_name=}, {@code lore=}); -1 otherwise.
     */
    int textValueStart(String typed, int bracket) {
        int segment = bracket + 1;
        int depth = 0;
        char quote = 0;
        for (int i = bracket + 1; i < typed.length(); i++) {
            char c = typed.charAt(i);
            if (quote != 0) {
                if (c == '\\') {
                    i++;
                } else if (c == quote) {
                    quote = 0;
                }
            } else if (c == '"' || c == '\'') {
                quote = c;
            } else if (c == '{' || c == '[' || c == '(') {
                depth++;
            } else if (c == '}' || c == ']' || c == ')') {
                depth--;
            } else if (depth == 0 && (c == ',' || (predicate && c == '|'))) {
                segment = i + 1;
            }
        }
        int equals = typed.indexOf('=', segment);
        if (equals < 0 || depth < 0) {
            return -1;
        }
        String name = keyOf(typed.substring(segment, equals));
        String bare = name.startsWith("minecraft:") ? name.substring("minecraft:".length()) : name;
        if (!isText(types.get(bare))) {
            return -1;
        }
        int value = equals + 1;
        while (value < typed.length() && Character.isWhitespace(typed.charAt(value))) {
            value++;
        }
        return value;
    }

    /** Where inside the typed text the name being written starts (after spaces). */
    static int nameStart(String typed, int bracket) {
        int segment = bracket + 1;
        int depth = 0;
        char quote = 0;
        for (int i = bracket + 1; i < typed.length(); i++) {
            char c = typed.charAt(i);
            if (quote != 0) {
                if (c == quote) {
                    quote = 0;
                }
            } else if (c == '"' || c == '\'') {
                quote = c;
            } else if (c == '{' || c == '[' || c == '(') {
                depth++;
            } else if (c == '}' || c == ']' || c == ')') {
                depth--;
            } else if (depth == 0 && (c == ',' || c == '|')) {
                segment = i + 1;
            }
        }
        while (segment < typed.length() && (Character.isWhitespace(typed.charAt(segment)) || typed.charAt(segment) == '!')) {
            segment++;
        }
        return segment;
    }

    private static String keyOf(String entry) {
        String key = entry.strip();
        int end = 0;
        while (end < key.length() && key.charAt(end) != '=' && key.charAt(end) != '~') {
            end++;
        }
        key = key.substring(0, end).strip();
        key = key.startsWith("!") ? key.substring(1).strip() : key;
        return key.startsWith(NAMESPACE) ? key.substring(NAMESPACE.length()) : key;
    }

    /** Splits {@code line[from, to)} at top-level commas (and {@code |} in predicates), respecting brackets and quotes. */
    private List<Entry> entries(String line, int from, int to) {
        List<Entry> entries = new ArrayList<>();
        int depth = 0;
        char quote = 0;
        int start = from;
        for (int i = from; i <= to; i++) {
            boolean end = i == to;
            if (!end) {
                char c = line.charAt(i);
                if (quote != 0) {
                    if (c == '\\') {
                        i++;
                    } else if (c == quote) {
                        quote = 0;
                    }
                    continue;
                }
                if (c == '"' || c == '\'') {
                    quote = c;
                } else if (c == '{' || c == '[' || c == '(') {
                    depth++;
                } else if (c == '}' || c == ']' || c == ')') {
                    depth--;
                }
                end = depth == 0 && (c == ',' || (predicate && c == '|'));
            }
            if (end) {
                entry(line, start, i, entries);
                start = i + 1;
            }
        }
        return entries;
    }

    private void entry(String line, int from, int to, List<Entry> entries) {
        int i = from;
        while (i < to && Character.isWhitespace(line.charAt(i))) {
            i++;
        }
        boolean removed = i < to && line.charAt(i) == '!';
        if (removed) {
            i++;
        }
        int keyStart = i;
        while (i < to && line.charAt(i) != '=' && line.charAt(i) != '~' && !Character.isWhitespace(line.charAt(i))) {
            i++;
        }
        int keyEnd = i;
        while (i < to && Character.isWhitespace(line.charAt(i))) {
            i++;
        }
        int valueStart = -1;
        int valueEnd = to;
        if (i < to && line.charAt(i) == '=') {
            valueStart = i + 1;
            while (valueStart < to && Character.isWhitespace(line.charAt(valueStart))) {
                valueStart++;
            }
            while (valueEnd > valueStart && Character.isWhitespace(line.charAt(valueEnd - 1))) {
                valueEnd--;
            }
            if (valueStart >= valueEnd) {
                valueStart = -1;
            }
        }
        if (keyEnd > keyStart) {
            entries.add(new Entry(removed, keyStart, keyEnd, valueStart, valueEnd));
        }
    }
}
