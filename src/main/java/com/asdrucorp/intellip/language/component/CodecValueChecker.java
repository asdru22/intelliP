package com.asdrucorp.intellip.language.component;

import com.asdrucorp.intellip.language.json.CodecType;
import com.asdrucorp.intellip.language.json.NumberRange;
import com.asdrucorp.intellip.language.snbt.SnbtNode;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Checks the numbers and names of an SNBT value against what the game's codec for it accepts: a number outside the
 * codec's range ({@code max_stack_size=100}, read with {@code ExtraCodecs.intRange(1, 99)}) and a name that is none of
 * an enum's ({@code rarity=legendary}). Walks into objects by the codec's fields, lists by their element and maps by
 * their value; anything the codec says less about is left alone. Every problem is a warning: the codec description is
 * read from the game's code and may miss a form the game also accepts.
 */
public final class CodecValueChecker {

    private static final int MAX_DEPTH = 16;

    private CodecValueChecker() {
    }

    /** The problems of {@code node}, a value read by {@code codec}. */
    public static List<ComponentChecker.Problem> check(SnbtNode node, CodecType codec) {
        List<ComponentChecker.Problem> problems = new ArrayList<>();
        check(node, codec, problems, 0);
        return problems;
    }

    private static void check(SnbtNode node, CodecType codec, List<ComponentChecker.Problem> problems, int depth) {
        if (node == null || codec == null || depth > MAX_DEPTH) {
            return;
        }
        switch (node) {
            case SnbtNode.Number number -> {
                NumberRange range = CodecType.rangeOf(codec);
                Double value = value(number);
                if (range != null && range.bounded() && value != null && !range.contains(value)) {
                    problems.add(new ComponentChecker.Problem(number.start(), number.end(),
                            range.outOfRange(number.text()), false));
                }
            }
            case SnbtNode.Text text -> {
                List<String> names = CodecType.namesOf(codec);
                if (names != null && !names.contains(text.value())) {
                    problems.add(new ComponentChecker.Problem(text.start(), text.end(),
                            CodecType.unknownName(text.value(), names), false));
                }
            }
            case SnbtNode.Compound compound -> {
                CodecType.Record record = single(codec, CodecType.Record.class);
                CodecType.MapOf map = single(codec, CodecType.MapOf.class);
                if (record != null && map == null) {
                    for (SnbtNode.Entry entry : compound.entries()) {
                        CodecType field = record.fields().get(entry.key());
                        if (field != null) {
                            check(entry.value(), field, problems, depth + 1);
                        }
                    }
                } else if (map != null && record == null) {
                    for (SnbtNode.Entry entry : compound.entries()) {
                        check(entry.value(), map.value(), problems, depth + 1);
                    }
                }
            }
            case SnbtNode.ListNode list -> {
                CodecType.ListOf of = single(codec, CodecType.ListOf.class);
                if (of != null) {
                    list.elements().forEach(element -> check(element, of.element(), problems, depth + 1));
                }
            }
            case SnbtNode.ArrayNode array -> {
                CodecType.ListOf of = single(codec, CodecType.ListOf.class);
                if (of != null) {
                    array.elements().forEach(element -> check(element, of.element(), problems, depth + 1));
                }
            }
            default -> {
            }
        }
    }

    /** The only form of {@code kind} the codec has (itself, or one member of a union), or null. */
    private static <T extends CodecType> T single(CodecType codec, Class<T> kind) {
        if (kind.isInstance(codec)) {
            return kind.cast(codec);
        }
        if (codec instanceof CodecType.Union(List<CodecType> members)) {
            T found = null;
            for (CodecType member : members) {
                if (kind.isInstance(member)) {
                    if (found != null) {
                        return null;
                    }
                    found = kind.cast(member);
                }
            }
            return found;
        }
        return null;
    }

    /**
     * The value of an SNBT number as written: decimal, {@code 0x} hex or {@code 0b} binary, with {@code _} separators,
     * a sign and a type suffix ({@code 5b}, {@code 1.5f}, {@code 200ub}); null when it cannot be read.
     */
    static Double value(SnbtNode.Number number) {
        String text = number.text().replace("_", "").toLowerCase(Locale.ROOT);
        if (number.suffix() != 0 && !text.isEmpty() && text.charAt(text.length() - 1) == number.suffix()) {
            text = text.substring(0, text.length() - 1);
        }
        if (text.endsWith("u") || text.endsWith("s") && !number.floating()) {
            text = text.substring(0, text.length() - 1);
        }
        boolean negative = text.startsWith("-");
        String digits = negative || text.startsWith("+") ? text.substring(1) : text;
        try {
            double value;
            if (digits.startsWith("0x")) {
                value = Long.parseLong(digits.substring(2), 16);
            } else if (digits.startsWith("0b")) {
                value = Long.parseLong(digits.substring(2), 2);
            } else {
                value = Double.parseDouble(digits);
            }
            return negative ? -value : value;
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
