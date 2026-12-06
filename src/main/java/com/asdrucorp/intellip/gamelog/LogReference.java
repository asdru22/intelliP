package com.asdrucorp.intellip.gamelog;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A resource id named in a log message, such as the {@code poopy:load} in {@code Failed to load function poopy:load}.
 * The words around it hint at what kind of file it is; {@link #bestMatch} finds that file among a data pack's files.
 *
 * @param id   the id as written, without a leading {@code #}
 * @param kind what the message says it is
 * @param line the 1-based line the message points at ({@code Whilst parsing command on line 4}), or 0
 */
public record LogReference(String id, Kind kind, int line) {

    public enum Kind { FUNCTION, TAG, ANY }

    /** Where in a text a reference was found; {@code end} is exclusive and {@code start} includes a leading {@code #}. */
    public record Found(int start, int end, LogReference reference) {
    }

    private static final Pattern ID = Pattern.compile("(?<![\\w.:/#\\\\-])(#?)([a-z0-9_.-]+):([a-z0-9_.-][a-z0-9_./-]*)(?![\\w:])");
    private static final Pattern LINE = Pattern.compile("\\bon line (\\d+)\\b");
    private static final Pattern WORD_BEFORE = Pattern.compile("([A-Za-z]+)\\s*$");
    private static final List<String> FUNCTION_FOLDERS = List.of("function", "functions");

    /** The references in {@code text}, in order. */
    public static List<Found> find(String text) {
        List<Found> found = new ArrayList<>();
        Matcher lineMatcher = LINE.matcher(text);
        int line = lineMatcher.find() ? Integer.parseInt(lineMatcher.group(1)) : 0;
        Matcher matcher = ID.matcher(text);
        while (matcher.find()) {
            String path = trimTrailing(matcher.group(3));
            if (path.isEmpty() || matcher.group(2).chars().noneMatch(Character::isLetter)) {
                continue;
            }
            boolean hash = !matcher.group(1).isEmpty();
            Kind kind = hash ? Kind.TAG : kindFromWordBefore(text.substring(0, matcher.start()));
            String id = matcher.group(2) + ":" + path;
            int end = matcher.start(2) + id.length();
            found.add(new Found(matcher.start(), end, new LogReference(id, kind, kind == Kind.FUNCTION ? line : 0)));
        }
        return found;
    }

    private static String trimTrailing(String path) {
        int end = path.length();
        while (end > 0 && (path.charAt(end - 1) == '.' || path.charAt(end - 1) == '/')) {
            end--;
        }
        return path.substring(0, end);
    }

    private static Kind kindFromWordBefore(String before) {
        Matcher word = WORD_BEFORE.matcher(before);
        if (!word.find()) {
            return Kind.ANY;
        }
        return switch (word.group(1).toLowerCase(Locale.ROOT)) {
            case "function" -> Kind.FUNCTION;
            case "tag" -> Kind.TAG;
            default -> Kind.ANY;
        };
    }

    public String namespace() {
        return id.substring(0, id.indexOf(':'));
    }

    public String path() {
        return id.substring(id.indexOf(':') + 1);
    }

    /**
     * The data pack file this reference most likely names.
     *
     * @param dataPackFiles files relative to a pack's {@code data/} folder with {@code /} separators, e.g.
     *                      {@code my_pack/function/tick.mcfunction}
     * @return one of {@code dataPackFiles}; functions win over other kinds for {@link Kind#ANY}, and tags come last
     */
    public Optional<String> bestMatch(Collection<String> dataPackFiles) {
        String prefix = namespace() + "/";
        String suffix = "/" + path();
        return dataPackFiles.stream()
                .filter(file -> file.startsWith(prefix))
                .map(file -> new Candidate(file, folderOf(file, prefix, suffix)))
                .filter(candidate -> candidate.folder != null && accepts(candidate.folder))
                .min(Comparator.comparingInt(candidate -> rank(candidate.folder)))
                .map(Candidate::file);
    }

    private record Candidate(String file, String folder) {
    }

    /** The kind folder between the namespace and the path ({@code function}, {@code tags/function} …), or null. */
    private static String folderOf(String file, String prefix, String suffix) {
        int dot = file.lastIndexOf('.');
        String withoutExtension = dot > file.lastIndexOf('/') ? file.substring(0, dot) : file;
        if (!withoutExtension.endsWith(suffix) || withoutExtension.length() <= prefix.length() + suffix.length()) {
            return null;
        }
        return withoutExtension.substring(prefix.length(), withoutExtension.length() - suffix.length());
    }

    private boolean accepts(String folder) {
        // Functions have no sub kinds: function/sub/load is the function sub/load, not load.
        for (String functions : FUNCTION_FOLDERS) {
            if (folder.startsWith(functions + "/") || folder.startsWith("tags/" + functions + "/")) {
                return false;
            }
        }
        return switch (kind) {
            case FUNCTION -> FUNCTION_FOLDERS.contains(folder);
            case TAG -> folder.startsWith("tags/");
            case ANY -> true;
        };
    }

    private static int rank(String folder) {
        if (FUNCTION_FOLDERS.contains(folder)) {
            return 0;
        }
        return folder.startsWith("tags/") ? 2 : 1;
    }
}
