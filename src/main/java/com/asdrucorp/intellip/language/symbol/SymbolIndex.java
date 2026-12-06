package com.asdrucorp.intellip.language.symbol;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Predicate;

/**
 * Where each objective, tag, storage and macro parameter of a project is mentioned: every function file with the symbols
 * it names, by line. Answers "go to definition" and "find usages"; {@link #summary} is what completion and checks need.
 * Immutable: {@link #with} and {@link #without} return changed copies.
 */
public final class SymbolIndex {

    public static final SymbolIndex EMPTY = new SymbolIndex(Map.of());

    /**
     * A mention in a file.
     *
     * @param line     0-based line
     * @param start    column where the name starts
     * @param end      column where it ends, exclusive
     * @param lineText the whole line, for showing the result
     */
    public record Occurrence(Path file, int line, int start, int end, String lineText, SymbolUse use) {

        public SymbolKey key() {
            return use.key();
        }
    }

    private final Map<Path, List<Occurrence>> files;

    private SymbolIndex(Map<Path, List<Occurrence>> files) {
        this.files = files;
    }

    /**
     * The occurrences of {@code uses} found in {@code text} of {@code file} (offsets absolute in the text).
     */
    public static List<Occurrence> occurrences(Path file, String text, List<SymbolUse> uses) {
        List<Occurrence> found = new ArrayList<>(uses.size());
        int line = 0;
        int lineStart = 0;
        List<SymbolUse> sorted = uses.stream().sorted(Comparator.comparingInt(SymbolUse::start)).toList();
        for (SymbolUse use : sorted) {
            int newline = text.indexOf('\n', lineStart);
            while (newline >= 0 && newline < use.start()) {
                line++;
                lineStart = newline + 1;
                newline = text.indexOf('\n', lineStart);
            }
            int lineEnd = newline < 0 ? text.length() : newline;
            String lineText = text.substring(lineStart, lineEnd);
            if (lineText.endsWith("\r")) {
                lineText = lineText.substring(0, lineText.length() - 1);
            }
            found.add(new Occurrence(file, line, use.start() - lineStart, use.end() - lineStart, lineText, use));
        }
        return List.copyOf(found);
    }

    /** This index with {@code file}'s mentions replaced. */
    public SymbolIndex with(Path file, List<Occurrence> occurrences) {
        if (Objects.equals(files.get(file), occurrences)) {
            return this;
        }
        Map<Path, List<Occurrence>> copy = new LinkedHashMap<>(files);
        copy.put(file, List.copyOf(occurrences));
        return new SymbolIndex(copy);
    }

    /** This index without {@code file}. */
    public SymbolIndex without(Path file) {
        if (!files.containsKey(file)) {
            return this;
        }
        Map<Path, List<Occurrence>> copy = new LinkedHashMap<>(files);
        copy.remove(file);
        return new SymbolIndex(copy);
    }

    /** This index keeping only the files {@code keep} accepts. */
    public SymbolIndex retain(Predicate<Path> keep) {
        if (files.keySet().stream().allMatch(keep)) {
            return this;
        }
        Map<Path, List<Occurrence>> copy = new LinkedHashMap<>(files);
        copy.keySet().removeIf(keep.negate());
        return new SymbolIndex(copy);
    }

    public boolean contains(Path file) {
        return files.containsKey(file);
    }

    /** What completion and checks need: names and definitions, without positions. */
    public ProjectSymbols summary() {
        List<SymbolUse> all = new ArrayList<>();
        files.values().forEach(occurrences -> occurrences.forEach(occurrence -> all.add(occurrence.use())));
        return ProjectSymbols.of(all);
    }

    /** Every mention of {@code key}, by file path then position. */
    public List<Occurrence> usages(SymbolKey key) {
        return files.values().stream().flatMap(List::stream).filter(occurrence -> occurrence.key().equals(key))
                .sorted(Comparator.comparing((Occurrence occurrence) -> occurrence.file().toString())
                        .thenComparingInt(Occurrence::line).thenComparingInt(Occurrence::start))
                .toList();
    }

    /** The mentions of {@code key} that create or write it. */
    public List<Occurrence> definitions(SymbolKey key) {
        return usages(key).stream().filter(occurrence -> occurrence.use().definition()).toList();
    }
}
