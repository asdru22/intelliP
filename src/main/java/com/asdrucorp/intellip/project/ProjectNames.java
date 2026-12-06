package com.asdrucorp.intellip.project;

import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

/** Rules for project folder names and pack namespaces. */
public final class ProjectNames {

    private static final Pattern NAMESPACE = Pattern.compile("[a-z0-9_.-]+");
    private static final Pattern NOT_NAMESPACE = Pattern.compile("[^a-z0-9_.-]+");
    private static final Pattern FORBIDDEN_IN_FOLDER = Pattern.compile("[<>:\"/\\\\|?*\\x00-\\x1F]");
    private static final Set<String> RESERVED = Set.of("con", "prn", "aux", "nul",
            "com1", "com2", "com3", "com4", "com5", "com6", "com7", "com8", "com9",
            "lpt1", "lpt2", "lpt3", "lpt4", "lpt5", "lpt6", "lpt7", "lpt8", "lpt9");

    private ProjectNames() {
    }

    /** A valid namespace for a project name: {@code "Graph Thing!"} becomes {@code "graph_thing"}. */
    public static String deriveNamespace(String projectName) {
        String lower = projectName.strip().toLowerCase(Locale.ROOT);
        String replaced = NOT_NAMESPACE.matcher(lower).replaceAll("_");
        return replaced.replaceAll("^_+|_+$", "");
    }

    public static boolean isValidNamespace(String namespace) {
        return NAMESPACE.matcher(namespace).matches();
    }

    /** Why {@code name} cannot be a folder name on common operating systems, or empty if it can. */
    public static Optional<String> folderNameProblem(String name) {
        if (name.isBlank()) {
            return Optional.of("Project name is required");
        }
        if (FORBIDDEN_IN_FOLDER.matcher(name).find()) {
            return Optional.of("Project name cannot contain < > : \" / \\ | ? *");
        }
        if (name.startsWith(" ") || name.endsWith(" ") || name.endsWith(".")) {
            return Optional.of("Project name cannot start with a space or end with a space or dot");
        }
        String base = name.contains(".") ? name.substring(0, name.indexOf('.')) : name;
        if (RESERVED.contains(base.toLowerCase(Locale.ROOT))) {
            return Optional.of("'" + name + "' is a reserved name on Windows");
        }
        return Optional.empty();
    }
}
