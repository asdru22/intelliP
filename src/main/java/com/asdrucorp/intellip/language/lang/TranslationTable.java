package com.asdrucorp.intellip.language.lang;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;

/**
 * Every translation of one {@code lang/} folder side by side: one row per key, one column per language, the default
 * language ({@link LangFile#DEFAULT_LANGUAGE}) first. A key a language has no entry for is <em>missing</em> there.
 *
 * @param defaultLanguage the language the others are translated from; always a column, even without a file
 * @param languages       the columns: the default language, then the others alphabetically
 * @param keys            the rows: the default language's keys in file order, then the keys only other languages have
 * @param values          language → key → translation
 * @param invalid         languages whose file is not a well-formed JSON object; they cannot be edited from the table
 */
public record TranslationTable(String defaultLanguage, List<String> languages, List<String> keys,
                               Map<String, Map<String, String>> values, Set<String> invalid) {

    /** The value {@link #fillFor} suggests for a missing translation, and the language it comes from. */
    public record Fill(String language, String value) {
    }

    public static final TranslationTable EMPTY = of(Map.of(), LangFile.DEFAULT_LANGUAGE);

    /** Builds the table of the language files whose texts are {@code texts} (language → file text). */
    public static TranslationTable of(Map<String, String> texts, String defaultLanguage) {
        List<String> languages = new ArrayList<>();
        languages.add(defaultLanguage);
        new TreeSet<>(texts.keySet()).stream().filter(language -> !language.equals(defaultLanguage))
                .forEach(languages::add);
        Map<String, Map<String, String>> values = new LinkedHashMap<>();
        Set<String> invalid = new TreeSet<>();
        Set<String> keys = new LinkedHashSet<>();
        for (String language : languages) {
            String text = texts.get(language);
            LangDocument document = LangDocument.parse(text == null ? "" : text);
            if (!document.valid()) {
                invalid.add(language);
            }
            values.put(language, document.entries());
            keys.addAll(document.entries().keySet());
        }
        return new TranslationTable(defaultLanguage, List.copyOf(languages), List.copyOf(keys),
                Collections.unmodifiableMap(values), Collections.unmodifiableSet(invalid));
    }

    /** The translation of {@code key} in {@code language}, or null if it is missing. */
    public String value(String key, String language) {
        Map<String, String> entries = values.get(language);
        return entries == null ? null : entries.get(key);
    }

    public boolean isMissing(String key, String language) {
        return value(key, language) == null;
    }

    /** Whether any language misses {@code key}. */
    public boolean hasMissing(String key) {
        return languages.stream().anyMatch(language -> isMissing(key, language));
    }

    /** How many cells are missing a translation. */
    public int missingCount() {
        int count = 0;
        for (String key : keys) {
            for (String language : languages) {
                if (isMissing(key, language)) {
                    count++;
                }
            }
        }
        return count;
    }

    /**
     * What to put in a missing cell: the default language's value, or, when the default language misses it too, the
     * value of the first language that has one. Empty when the cell is not missing.
     */
    public Optional<Fill> fillFor(String key, String language) {
        if (!isMissing(key, language)) {
            return Optional.empty();
        }
        return languages.stream().filter(other -> !other.equals(language) && !isMissing(key, other))
                .findFirst().map(other -> new Fill(other, value(key, other)));
    }

    /** A value as one line of a table cell: backslashes and line breaks are written as escapes. */
    public static String toCell(String value) {
        return value.replace("\\", "\\\\").replace("\n", "\\n");
    }

    /** The value a cell's text stands for; reverses {@link #toCell}. A lone backslash stays a backslash. */
    public static String fromCell(String cell) {
        StringBuilder value = new StringBuilder(cell.length());
        for (int i = 0; i < cell.length(); i++) {
            char c = cell.charAt(i);
            if (c == '\\' && i + 1 < cell.length() && (cell.charAt(i + 1) == '\\' || cell.charAt(i + 1) == 'n')) {
                value.append(cell.charAt(++i) == 'n' ? '\n' : '\\');
            } else {
                value.append(c);
            }
        }
        return value.toString();
    }
}
