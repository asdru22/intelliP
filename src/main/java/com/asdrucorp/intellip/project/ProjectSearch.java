package com.asdrucorp.intellip.project;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

/**
 * Searching a project folder: text in files ({@code Ctrl+Shift+F}), file names, and the replacement text of a match.
 * Plain Java. Excluded names ({@code .git}…) are skipped; symbolic links and junctions are never followed (pack links
 * point into worlds); binary and very large files are skipped.
 */
public final class ProjectSearch {

    /** What to look for. */
    public record Query(String text, boolean matchCase, boolean wholeWord, boolean regex) {

        public Query {
            text = text == null ? "" : text;
        }

        public boolean isEmpty() {
            return text.isEmpty();
        }

        /** @throws PatternSyntaxException if {@code regex} is set and the text is not a valid pattern */
        public Pattern pattern() {
            String body = regex ? text : Pattern.quote(text);
            if (wholeWord) {
                body = "(?<![\\p{L}\\p{N}_])(?:" + body + ")(?![\\p{L}\\p{N}_])";
            }
            return Pattern.compile(body, matchCase ? 0 : Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
        }
    }

    /** A match: 1-based {@code line}, and the match's {@code [start, end)} within {@code lineText}. */
    public record Match(Path file, int line, int start, int end, String lineText) {
    }

    /** Files at most this big are searched. */
    static final long MAX_FILE_SIZE = 4L * 1024 * 1024;

    private final Set<String> excluded;

    public ProjectSearch(Collection<String> excludedNames) {
        this.excluded = Set.copyOf(excludedNames);
    }

    /**
     * The matches of {@code query} in the text files below {@code root}, in path order, at most {@code limit}.
     * {@code openText} gives the text of files that are open in an editor, which wins over what is on disk.
     *
     * @throws PatternSyntaxException for an invalid regular expression
     */
    public List<Match> find(Path root, Query query, Function<Path, Optional<String>> openText, int limit) throws IOException {
        return find(root, query, openText, limit, () -> false);
    }

    /** Like {@link #find(Path, Query, Function, int)}, but stops early (returning what it has) once {@code cancelled} is true. */
    public List<Match> find(Path root, Query query, Function<Path, Optional<String>> openText, int limit,
                            BooleanSupplier cancelled) throws IOException {
        if (query.isEmpty()) {
            return List.of();
        }
        Pattern pattern = query.pattern();
        List<Match> matches = new ArrayList<>();
        for (Path file : files(root)) {
            if (matches.size() >= limit || cancelled.getAsBoolean()) {
                break;
            }
            Optional<String> text = openText.apply(file).or(() -> readText(file));
            text.ifPresent(content -> collect(file, content, pattern, matches, limit));
        }
        return matches;
    }

    private static void collect(Path file, String content, Pattern pattern, List<Match> out, int limit) {
        int lineNumber = 0;
        int from = 0;
        while (from <= content.length() && out.size() < limit) {
            int newline = content.indexOf('\n', from);
            int end = newline < 0 ? content.length() : newline;
            String line = content.substring(from, end);
            if (line.endsWith("\r")) {
                line = line.substring(0, line.length() - 1);
            }
            lineNumber++;
            Matcher matcher = pattern.matcher(line);
            while (matcher.find() && out.size() < limit) {
                if (matcher.end() > matcher.start()) {
                    out.add(new Match(file, lineNumber, matcher.start(), matcher.end(), line));
                }
            }
            if (newline < 0) {
                break;
            }
            from = newline + 1;
        }
    }

    /** {@code text} with every match of {@code query} replaced; {@code $1} style groups work for regular expressions. */
    public static String replaceAll(String text, Query query, String replacement) {
        Matcher matcher = query.pattern().matcher(text);
        return matcher.replaceAll(query.regex() ? replacement : Matcher.quoteReplacement(replacement));
    }

    /** How many matches {@code query} has in {@code text} (empty matches do not count). */
    public static int count(String text, Query query) {
        Matcher matcher = query.pattern().matcher(text);
        int count = 0;
        while (matcher.find()) {
            if (matcher.end() > matcher.start()) {
                count++;
            }
        }
        return count;
    }

    /**
     * The files below {@code root} whose name fits {@code input}, best first, at most {@code limit}. {@code *} and
     * {@code ?} are wildcards; otherwise the name must contain the text, or the text's letters in order (a fuzzy match,
     * like JetBrains' Go to File). Text with a {@code /} is matched against the path below {@code root}.
     */
    public List<Path> findFiles(Path root, String input, int limit) throws IOException {
        String needle = input.trim().replace('\\', '/').toLowerCase(Locale.ROOT);
        if (needle.isEmpty()) {
            return List.of();
        }
        Pattern wildcard = needle.contains("*") || needle.contains("?") ? wildcard(needle) : null;
        record Ranked(Path file, int rank, String relative) {
        }
        List<Ranked> ranked = new ArrayList<>();
        for (Path file : files(root)) {
            String relative = root.relativize(file).toString().replace('\\', '/');
            String name = file.getFileName().toString().toLowerCase(Locale.ROOT);
            String subject = needle.contains("/") ? relative.toLowerCase(Locale.ROOT) : name;
            int rank = wildcard != null ? (wildcard.matcher(subject).find() ? 1 : -1) : rank(subject, needle);
            if (rank >= 0) {
                ranked.add(new Ranked(file, rank, relative));
            }
        }
        return ranked.stream()
                .sorted(Comparator.comparingInt(Ranked::rank)
                        .thenComparingInt((Ranked r) -> r.relative().length())
                        .thenComparing(Ranked::relative))
                .limit(limit)
                .map(Ranked::file)
                .toList();
    }

    /** 0 = the name starts with the text, 1 = contains it, 2 = has its letters in order, -1 = no match. */
    private static int rank(String subject, String needle) {
        if (subject.startsWith(needle)) {
            return 0;
        }
        if (subject.contains(needle)) {
            return 1;
        }
        int at = 0;
        for (int i = 0; i < subject.length() && at < needle.length(); i++) {
            if (subject.charAt(i) == needle.charAt(at)) {
                at++;
            }
        }
        return at == needle.length() ? 2 : -1;
    }

    private static Pattern wildcard(String glob) {
        StringBuilder regex = new StringBuilder();
        for (char c : glob.toCharArray()) {
            switch (c) {
                case '*' -> regex.append(".*");
                case '?' -> regex.append('.');
                default -> regex.append(Pattern.quote(String.valueOf(c)));
            }
        }
        return Pattern.compile(regex.toString());
    }

    /** Regular files below {@code root} in path order, skipping excluded names and links. */
    private List<Path> files(Path root) throws IOException {
        List<Path> files = new ArrayList<>();
        Files.walkFileTree(root, new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) {
                boolean skip = !dir.equals(root) && (excluded.contains(dir.getFileName().toString())
                        || attrs.isSymbolicLink() || attrs.isOther());
                return skip ? FileVisitResult.SKIP_SUBTREE : FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
                if (attrs.isRegularFile() && !excluded.contains(file.getFileName().toString())) {
                    files.add(file);
                }
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFileFailed(Path file, IOException e) {
                return FileVisitResult.CONTINUE;
            }
        });
        files.sort(Comparator.comparing(Path::toString, String.CASE_INSENSITIVE_ORDER));
        return files;
    }

    /** The text of {@code file}, or empty if it is too big, binary or not UTF-8. */
    private static Optional<String> readText(Path file) {
        try {
            if (Files.size(file) > MAX_FILE_SIZE) {
                return Optional.empty();
            }
            byte[] bytes = Files.readAllBytes(file);
            for (int i = 0, n = Math.min(bytes.length, 8000); i < n; i++) {
                if (bytes[i] == 0) {
                    return Optional.empty();
                }
            }
            return Optional.of(StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(bytes)).toString());
        } catch (IOException | RuntimeException e) {
            return Optional.empty();
        }
    }

    /** The text of {@code file} for replacing in it; empty when {@link #readText} would skip it. */
    public static Optional<String> text(Path file) {
        return readText(file);
    }
}
