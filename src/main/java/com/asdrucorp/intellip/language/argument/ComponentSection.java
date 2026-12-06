package com.asdrucorp.intellip.language.argument;

/**
 * The {@code [name=value, …]} section of an item in a command, rewritten as one SNBT compound
 * ({@code {"name":value, …}}) so the JSON schema of item components completes and links inside its values.
 * Removed components ({@code !name}), predicate tests ({@code damage~{…}}) and a name still being written become spaces.
 *
 * @param text the compound
 * @param back for each offset of {@code text} (and its end), the offset in the section it came from
 */
public record ComponentSection(String text, int[] back) {

    /** Rewrites {@code section}, which starts with its {@code [}; {@code predicate} also splits at {@code |}. */
    public static ComponentSection of(String section, boolean predicate) {
        StringBuilder out = new StringBuilder(section.length() + 16);
        int[] back = new int[section.length() * 2 + 8];
        int length = 0;
        out.append('{');
        back[length++] = 0;
        int segment = 1;
        int i;
        int end = section.length();
        while (segment <= end) {
            // the segment runs to the next top-level separator, closing bracket or end
            int depth = 0;
            char quote = 0;
            int separator = -1;
            boolean closed = false;
            for (i = segment; i < end; i++) {
                char c = section.charAt(i);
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
                } else if ((c == '}' || c == ']' || c == ')') && depth > 0) {
                    depth--;
                } else if (c == ']') {
                    closed = true;
                    break;
                } else if (depth == 0 && (c == ',' || (predicate && c == '|'))) {
                    separator = i;
                    break;
                }
            }
            int stop = Math.min(i, end);
            int equals = keyEnd(section, segment, stop);
            String key = equals < 0 ? "" : section.substring(segment, equals).strip();
            if (equals < 0 || key.isEmpty() || key.startsWith("!")) {
                for (int k = segment; k < stop; k++) {
                    out.append(' ');
                    back = grow(back, length + 1);
                    back[length++] = k;
                }
            } else {
                int keyStart = section.indexOf(key, segment);
                for (int k = segment; k < keyStart; k++) {
                    out.append(' ');
                    back = grow(back, length + 1);
                    back[length++] = k;
                }
                back = grow(back, length + key.length() + 3);
                out.append('"');
                back[length++] = keyStart;
                for (int k = 0; k < key.length(); k++) {
                    out.append(key.charAt(k));
                    back[length++] = keyStart + k;
                }
                out.append('"');
                back[length++] = keyStart + key.length();
                for (int k = keyStart + key.length(); k < stop; k++) {
                    char c = section.charAt(k);
                    out.append(k == equals ? ':' : c);
                    back = grow(back, length + 1);
                    back[length++] = k;
                }
            }
            if (separator >= 0) {
                out.append(',');
                back = grow(back, length + 1);
                back[length++] = separator;
                segment = separator + 1;
                continue;
            }
            if (closed) {
                out.append('}');
                back = grow(back, length + 1);
                back[length++] = stop;
                stop++;
            }
            back = grow(back, length + 1);
            back[length] = stop;
            break;
        }
        int[] trimmed = new int[length + 1];
        System.arraycopy(back, 0, trimmed, 0, length + 1);
        return new ComponentSection(out.toString(), trimmed);
    }

    /** The offset in {@code text} of the character that came from {@code original} of the section (or the nearest before). */
    public int toText(int original) {
        int found = 0;
        for (int i = 0; i < back.length; i++) {
            if (back[i] <= original) {
                found = i;
            }
        }
        return found;
    }

    /** Where the name of a {@code name=value} segment ends: its top-level {@code =}; -1 for a test ({@code ~}) or none. */
    private static int keyEnd(String section, int from, int to) {
        for (int i = from; i < to; i++) {
            char c = section.charAt(i);
            if (c == '=') {
                return i;
            }
            if (c == '~' || c == '{' || c == '[' || c == '"' || c == '\'') {
                return -1;
            }
        }
        return -1;
    }

    private static int[] grow(int[] array, int needed) {
        if (needed < array.length) {
            return array;
        }
        int[] bigger = new int[Math.max(needed + 1, array.length * 2)];
        System.arraycopy(array, 0, bigger, 0, array.length);
        return bigger;
    }
}
