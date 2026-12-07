package com.asdrucorp.intellip.language.json;

import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Deque;
import java.util.regex.Pattern;

/**
 * SNBT ({@code {pools:[{rolls:1}], type:'minecraft:chest'}}) rewritten so the tolerant {@link JsonDocument} parser reads
 * the same tree: keys followed by their {@code :} are quoted (SNBT writes {@code key:value} with no space, which the
 * JSON parser would read as one word), single-quoted strings get double quotes. Bare values ({@code 1b}, {@code true})
 * and a key still being typed stay as they are.
 *
 * @param text the JSON text
 * @param back for each offset of {@link #text} (and its end), the offset of the SNBT it came from
 */
record SnbtAsJson(String text, int[] back) {

    static SnbtAsJson of(String snbt) {
        StringBuilder text = new StringBuilder(snbt.length() + 16);
        int[] back = new int[snbt.length() * 3 + 2];
        Deque<Boolean> compounds = new ArrayDeque<>();
        boolean expectKey = false;
        int i = 0;
        while (i < snbt.length()) {
            char c = snbt.charAt(i);
            if (c == '"' || c == '\'') {
                back = put(text, back, '"', i);
                int j = i + 1;
                while (j < snbt.length() && snbt.charAt(j) != c) {
                    char d = snbt.charAt(j);
                    if (d == '\\' && j + 1 < snbt.length()) {
                        back = put(text, back, d, j);
                        back = put(text, back, snbt.charAt(j + 1) == '\'' ? '\'' : snbt.charAt(j + 1), j + 1);
                        j += 2;
                        continue;
                    }
                    if (d == '"') {
                        back = put(text, back, '\\', j);
                    }
                    back = put(text, back, d, j);
                    j++;
                }
                if (j < snbt.length()) {
                    back = put(text, back, '"', j);
                    j++;
                }
                i = j;
                expectKey = false;
                continue;
            }
            if (expectKey && isWordChar(c)) {
                int end = i;
                while (end < snbt.length() && isWordChar(snbt.charAt(end))) {
                    end++;
                }
                int next = end;
                while (next < snbt.length() && Character.isWhitespace(snbt.charAt(next))) {
                    next++;
                }
                boolean keyed = next < snbt.length() && snbt.charAt(next) == ':';
                if (keyed) {
                    back = put(text, back, '"', i);
                }
                for (int k = i; k < end; k++) {
                    back = put(text, back, snbt.charAt(k), k);
                }
                if (keyed) {
                    back = put(text, back, '"', end);
                }
                i = end;
                expectKey = false;
                continue;
            }
            if (isWordChar(c)) {
                // a bare value: a typed number (5b, 2.5f) loses its suffix, so ranges apply
                int end = i;
                while (end < snbt.length() && isWordChar(snbt.charAt(end))) {
                    end++;
                }
                int stop = TYPED_NUMBER.matcher(snbt.substring(i, end)).matches() ? end - 1 : end;
                for (int k = i; k < stop; k++) {
                    back = put(text, back, snbt.charAt(k), k);
                }
                i = end;
                continue;
            }
            switch (c) {
                case '{' -> {
                    compounds.push(true);
                    expectKey = true;
                }
                case '[' -> {
                    compounds.push(false);
                    expectKey = false;
                }
                case '}', ']' -> {
                    if (!compounds.isEmpty()) {
                        compounds.pop();
                    }
                    expectKey = false;
                }
                case ',' -> expectKey = !compounds.isEmpty() && compounds.peek();
                case ':' -> expectKey = false;
                default -> {
                }
            }
            back = put(text, back, c, i);
            i++;
        }
        back = ensure(back, text.length() + 1);
        back[text.length()] = snbt.length();
        return new SnbtAsJson(text.toString(), back);
    }

    private static final Pattern TYPED_NUMBER =
            Pattern.compile("[-+]?(\\d+(\\.\\d*)?|\\.\\d+)([eE][-+]?\\d+)?[bBsSlLfFdD]");

    /** Characters of a bare SNBT word. */
    private static boolean isWordChar(char c) {
        return c >= 'a' && c <= 'z' || c >= 'A' && c <= 'Z' || c >= '0' && c <= '9' || c == '_' || c == '-'
                || c == '.' || c == '+';
    }

    private static int[] put(StringBuilder text, int[] back, char c, int from) {
        back = ensure(back, text.length() + 1);
        back[text.length()] = from;
        text.append(c);
        return back;
    }

    private static int[] ensure(int[] back, int size) {
        return back.length >= size ? back : Arrays.copyOf(back, Math.max(size, back.length * 2));
    }
}
