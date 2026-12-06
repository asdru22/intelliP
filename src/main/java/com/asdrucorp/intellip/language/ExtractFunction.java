package com.asdrucorp.intellip.language;

import java.util.LinkedHashSet;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Extract Function: moves whole lines of a function into a new function and leaves a call to it in their place, like
 * JetBrains' Extract Method. Pure text work; the presenter creates the file and edits the document.
 *
 * <p>The new function's id is a {@linkplain Proposal#folder() folder} ({@code my_pack:util}, the namespace alone for its
 * root) plus a {@linkplain Proposal#name() name}, both following the game's rules for resource locations. Lines that
 * start with {@code $} are macro lines: the call then forwards every {@code $(name)} they use as a macro argument
 * ({@code $function my_pack:util/x {id:"$(id)"}}), since the substituted text is the same whether the value was a
 * number or a string.
 */
public final class ExtractFunction {

    /** The name the new function gets unless the user picks another, numbered when taken. */
    public static final String DEFAULT_NAME = "extracted";

    private static final Pattern NAMESPACE = Pattern.compile("[a-z0-9_.\\-]+");
    private static final Pattern PATH = Pattern.compile("[a-z0-9_.\\-/]+");
    private static final Pattern MACRO_PARAMETER = Pattern.compile("\\$\\(([A-Za-z0-9_]+)\\)");

    private ExtractFunction() {
    }

    /**
     * What gets extracted by default.
     *
     * @param start    offset of the first extracted character (start of a line)
     * @param end      offset just past the last extracted line, its line break excluded
     * @param commands the extracted lines
     * @param folder   the new function's folder, as an id prefix without trailing slash: the source function's folder
     * @param name     a free name in that folder
     */
    public record Proposal(int start, int end, String commands, String folder, String name) {
    }

    /**
     * The whole lines the selection {@code [selectionStart, selectionEnd)} touches (the caret's line when nothing is
     * selected; a selection ending at the start of a line leaves that line out), proposed for extraction from the
     * function {@code sourceId}. Empty when those lines hold nothing but blanks and comments.
     *
     * @param taken whether a function id already exists, to number the default name past it
     */
    public static Optional<Proposal> propose(String text, int selectionStart, int selectionEnd, String sourceId,
                                             Predicate<String> taken) {
        int from = Math.clamp(Math.min(selectionStart, selectionEnd), 0, text.length());
        int to = Math.clamp(Math.max(selectionStart, selectionEnd), 0, text.length());
        if (to > from && text.charAt(to - 1) == '\n') {
            to--;
        }
        int start = text.lastIndexOf('\n', from - 1) + 1;
        int newline = text.indexOf('\n', to);
        int end = newline < 0 ? text.length() : newline;
        if (end > start && text.charAt(end - 1) == '\r') {
            end--;
        }
        String commands = text.substring(start, end);
        if (!hasCommand(commands)) {
            return Optional.empty();
        }
        String folder = folderOf(sourceId);
        String name = DEFAULT_NAME;
        for (int i = 2; taken.test(id(folder, name)); i++) {
            name = DEFAULT_NAME + "_" + i;
        }
        return Optional.of(new Proposal(start, end, commands, folder, name));
    }

    /** {@code my_pack:util/math} → {@code my_pack:util}; {@code my_pack:tick} → {@code my_pack:}. */
    public static String folderOf(String functionId) {
        int colon = functionId.indexOf(':');
        int slash = functionId.lastIndexOf('/');
        return slash > colon ? functionId.substring(0, slash) : functionId.substring(0, colon + 1);
    }

    /** The id of function {@code name} in {@code folder}: {@code my_pack:util} + {@code x} → {@code my_pack:util/x}. */
    public static String id(String folder, String name) {
        String trimmed = folder.strip();
        while (trimmed.endsWith("/")) {
            trimmed = trimmed.substring(0, trimmed.length() - 1);
        }
        String separator = trimmed.endsWith(":") ? "" : "/";
        return trimmed + separator + name.strip();
    }

    /** What is wrong with a folder and name the user gave, or null when they make a valid function id. */
    public static String problem(String folder, String name, String commands) {
        String trimmedFolder = folder.strip();
        int colon = trimmedFolder.indexOf(':');
        if (colon <= 0) {
            return "The folder starts with a namespace: my_pack: or my_pack:path";
        }
        if (!NAMESPACE.matcher(trimmedFolder.substring(0, colon)).matches()) {
            return "The namespace may only use a-z, 0-9, _, - and .";
        }
        String path = trimmedFolder.substring(colon + 1);
        while (path.endsWith("/")) {
            path = path.substring(0, path.length() - 1);
        }
        if (!path.isEmpty() && (!PATH.matcher(path).matches() || path.startsWith("/") || path.contains("//"))) {
            return "The folder may only use a-z, 0-9, _, -, . and /";
        }
        String trimmedName = name.strip();
        if (trimmedName.isEmpty()) {
            return "Enter a name";
        }
        if (!PATH.matcher(trimmedName).matches() || trimmedName.startsWith("/") || trimmedName.endsWith("/")
                || trimmedName.contains("//")) {
            return "The name may only use a-z, 0-9, _, -, . and /";
        }
        if (!hasCommand(commands)) {
            return "Nothing to extract";
        }
        return null;
    }

    /**
     * The line that replaces the extracted ones: the first line's indentation and {@code function <id>}, a macro line
     * forwarding the macro arguments when the extracted lines use any.
     */
    public static String call(String id, String commands) {
        String indentation = commands.substring(0, commands.length() - commands.stripLeading().length());
        int lineBreak = indentation.lastIndexOf('\n');
        indentation = indentation.substring(lineBreak + 1).replace("\r", "");
        Set<String> parameters = macroParameters(commands);
        if (parameters.isEmpty()) {
            return indentation + "function " + id;
        }
        StringBuilder arguments = new StringBuilder();
        for (String parameter : parameters) {
            arguments.append(arguments.isEmpty() ? "" : ", ").append(parameter).append(":\"$(").append(parameter)
                    .append(")\"");
        }
        return indentation + "$function " + id + " {" + arguments + "}";
    }

    /** The new function's file content: the commands, ending with one line break. */
    public static String content(String commands) {
        String text = commands.replace("\r\n", "\n");
        return text.endsWith("\n") ? text : text + "\n";
    }

    /** The {@code $(name)} parameters the macro lines of {@code commands} use, in order of first use. */
    public static Set<String> macroParameters(String commands) {
        Set<String> parameters = new LinkedHashSet<>();
        for (String line : commands.split("\n", -1)) {
            if (!line.stripLeading().startsWith("$")) {
                continue;
            }
            Matcher matcher = MACRO_PARAMETER.matcher(line);
            while (matcher.find()) {
                parameters.add(matcher.group(1));
            }
        }
        return parameters;
    }

    private static boolean hasCommand(String commands) {
        for (String line : commands.split("\n", -1)) {
            String trimmed = line.strip();
            if (!trimmed.isEmpty() && !trimmed.startsWith("#")) {
                return true;
            }
        }
        return false;
    }
}
