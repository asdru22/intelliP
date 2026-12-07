package com.asdrucorp.intellip.project;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.FileTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Structures saved in a world (by a structure block or {@code /structure save}) and where they are copied to in the
 * project's data packs. The game writes them to {@code <world>/generated/<namespace>/structures/<path>.nbt} (older
 * versions and some newer ones {@code structure/}; both are read, the newer file wins when both have one id).
 *
 * <p>{@link Rule}s map them onto data packs: the first rule whose source matches decides the data pack, namespace and
 * folder. Without rules every structure keeps its id and goes to the first data pack. Structures no rule matches are
 * listed but not copied.
 */
public final class WorldStructures {

    /** The folder below a world that holds saved structures. */
    public static final String GENERATED = "generated";
    private static final List<String> FOLDERS = List.of("structures", "structure");
    private static final Pattern NAMESPACE = Pattern.compile("[a-z0-9_.\\-]+");
    private static final Pattern PATH = Pattern.compile("[a-z0-9_.\\-/]+");

    private WorldStructures() {
    }

    /** A structure saved in the world. */
    public record Structure(String namespace, String path, Path file) {
        public String id() {
            return namespace + ":" + path;
        }
    }

    /**
     * Where structures go. Blank fields mean "any" (source) or "keep" (destination).
     *
     * @param sourceNamespace the world namespace it takes, blank for any
     * @param sourceFolder    the folder of the structure's path it takes ({@code rooms} takes {@code rooms/a}), blank for
     *                        any; this part is replaced by {@code folder}
     * @param pack            the data pack it copies into, relative to the project ({@code datapack}), blank for the
     *                        first one
     * @param namespace       the namespace it copies into, blank for the structure's own
     * @param folder          the folder put in place of {@code sourceFolder}, blank for none
     */
    public record Rule(String sourceNamespace, String sourceFolder, String pack, String namespace, String folder) {

        /** Every structure, its id kept, into the first data pack. */
        public static final Rule IDENTITY = new Rule("", "", "", "", "");

        public Rule {
            sourceNamespace = clean(sourceNamespace);
            sourceFolder = folder(sourceFolder);
            pack = pack == null ? "" : pack.strip().replace('\\', '/');
            namespace = clean(namespace);
            folder = folder(folder);
        }

        private static String clean(String text) {
            return text == null ? "" : text.strip();
        }

        private static String folder(String text) {
            String cleaned = clean(text).replace('\\', '/');
            while (cleaned.startsWith("/")) {
                cleaned = cleaned.substring(1);
            }
            while (cleaned.endsWith("/")) {
                cleaned = cleaned.substring(0, cleaned.length() - 1);
            }
            return cleaned;
        }

        public boolean matches(Structure structure) {
            return (sourceNamespace.isEmpty() || sourceNamespace.equals(structure.namespace()))
                    && (sourceFolder.isEmpty() || structure.path().startsWith(sourceFolder + "/"));
        }

        /** The structure's id in the data pack: namespace and path with the source folder replaced. */
        public String targetId(Structure structure) {
            String rest = sourceFolder.isEmpty() ? structure.path() : structure.path().substring(sourceFolder.length() + 1);
            String path = folder.isEmpty() ? rest : folder + "/" + rest;
            return (namespace.isEmpty() ? structure.namespace() : namespace) + ":" + path;
        }

        /** What is wrong with the rule, or empty. */
        public Optional<String> problem() {
            if (!sourceNamespace.isEmpty() && !NAMESPACE.matcher(sourceNamespace).matches()) {
                return Optional.of("Source namespace '" + sourceNamespace + "' may only use a-z 0-9 _ . -");
            }
            if (!namespace.isEmpty() && !NAMESPACE.matcher(namespace).matches()) {
                return Optional.of("Namespace '" + namespace + "' may only use a-z 0-9 _ . -");
            }
            for (String path : List.of(sourceFolder, folder)) {
                if (!path.isEmpty() && (!PATH.matcher(path).matches() || hasDotSegment(path))) {
                    return Optional.of("Folder '" + path + "' may only use a-z 0-9 _ . - /");
                }
            }
            boolean outside;
            try {
                outside = hasDotSegment(pack) || pack.startsWith("/") || Path.of(pack).isAbsolute();
            } catch (InvalidPathException e) {
                outside = true;
            }
            if (outside) {
                return Optional.of("Data pack '" + pack + "' must be a folder inside the project");
            }
            return Optional.empty();
        }

        private static boolean hasDotSegment(String path) {
            for (String segment : path.split("[/\\\\]")) {
                if (segment.equals(".") || segment.equals("..")) {
                    return true;
                }
            }
            return false;
        }
    }

    /** How the copy in the data pack compares with the world's structure. */
    public enum Status {
        /** The data pack has no such file yet. */
        NEW,
        /** The data pack's file differs: copying replaces it. */
        CHANGED,
        /** The data pack's file is the same. */
        UP_TO_DATE,
        /** No rule takes the structure. */
        NO_RULE
    }

    /** One world structure and where it goes ({@code target} null when no rule takes it). */
    public record Copy(Structure source, Path target, Status status) {
    }

    /**
     * Everything copying needs.
     *
     * @param world           the world structures are read from
     * @param project         the project folder, which data pack folders of rules are relative to
     * @param dataPacks       the project's data packs (folders holding {@code data/}), first one the default
     * @param structureFolder the folder below {@code data/<ns>/} that holds structures in this version
     *                        ({@code structure}, {@code structures} before 1.21)
     * @param rules           the rules, first match wins; empty = {@link Rule#IDENTITY}
     */
    public record Setup(Path world, Path project, List<Path> dataPacks, String structureFolder, List<Rule> rules) {

        public Setup {
            dataPacks = List.copyOf(dataPacks);
            rules = List.copyOf(rules);
        }

        /** The structures saved in the world, by id. */
        public List<Structure> structures() {
            return list(world);
        }

        /** Where {@code structure} goes, or empty when no rule takes it (or there is no data pack to copy into). */
        public Optional<Path> target(Structure structure) {
            for (Rule rule : rules.isEmpty() ? List.of(Rule.IDENTITY) : rules) {
                if (rule.problem().isPresent() || !rule.matches(structure)) {
                    continue;
                }
                Path pack;
                if (rule.pack().isEmpty()) {
                    if (dataPacks.isEmpty()) {
                        return Optional.empty();
                    }
                    pack = dataPacks.getFirst();
                } else {
                    pack = project.resolve(rule.pack()).normalize();
                }
                String id = rule.targetId(structure);
                int colon = id.indexOf(':');
                Path file = pack.resolve("data").resolve(id.substring(0, colon)).resolve(structureFolder);
                for (String part : id.substring(colon + 1).split("/")) {
                    file = file.resolve(part);
                }
                return Optional.of(file.resolveSibling(file.getFileName() + ".nbt"));
            }
            return Optional.empty();
        }

        /** Every world structure with where it goes and whether it is copied already. */
        public List<Copy> plan() {
            List<Copy> copies = new ArrayList<>();
            for (Structure structure : structures()) {
                copies.add(copy(structure));
            }
            return copies;
        }

        /** The world structure that copies onto {@code file}, if any. */
        public Optional<Copy> onto(Path file) {
            Path wanted = file.toAbsolutePath().normalize();
            return plan().stream()
                    .filter(copy -> copy.target() != null && copy.target().toAbsolutePath().normalize().equals(wanted))
                    .findFirst();
        }

        private Copy copy(Structure structure) {
            Optional<Path> target = target(structure);
            if (target.isEmpty()) {
                return new Copy(structure, null, Status.NO_RULE);
            }
            return new Copy(structure, target.get(), status(structure.file(), target.get()));
        }
    }

    /** The structures saved in {@code world} ({@code generated/<ns>/structures/**.nbt}), sorted by id. */
    public static List<Structure> list(Path world) {
        Path generated = world == null ? null : world.resolve(GENERATED);
        if (generated == null || !Files.isDirectory(generated)) {
            return List.of();
        }
        Map<String, Structure> byId = new LinkedHashMap<>();
        try (Stream<Path> namespaces = Files.list(generated)) {
            for (Path namespace : namespaces.filter(Files::isDirectory).sorted().toList()) {
                for (String name : FOLDERS) {
                    Path root = namespace.resolve(name);
                    if (!Files.isDirectory(root)) {
                        continue;
                    }
                    try (Stream<Path> files = Files.walk(root)) {
                        for (Path file : files.filter(f -> f.getFileName().toString().endsWith(".nbt"))
                                .filter(Files::isRegularFile).toList()) {
                            String path = root.relativize(file).toString().replace('\\', '/');
                            Structure structure = new Structure(namespace.getFileName().toString(),
                                    path.substring(0, path.length() - ".nbt".length()), file);
                            byId.merge(structure.id(), structure,
                                    (old, found) -> modified(found.file()).compareTo(modified(old.file())) > 0 ? found : old);
                        }
                    }
                }
            }
        } catch (IOException e) {
            return List.of();
        }
        return byId.values().stream().sorted(Comparator.comparing(Structure::id)).toList();
    }

    /** Copies the world's file over the data pack's (creating folders), unless they are the same already. */
    public static void copy(Copy copy) throws IOException {
        if (copy.target() == null) {
            throw new IOException("no rule takes " + copy.source().id());
        }
        Files.createDirectories(copy.target().getParent());
        Files.copy(copy.source().file(), copy.target(), StandardCopyOption.REPLACE_EXISTING);
    }

    static Status status(Path source, Path target) {
        if (!Files.isRegularFile(target)) {
            return Status.NEW;
        }
        try {
            return Files.mismatch(source, target) == -1 ? Status.UP_TO_DATE : Status.CHANGED;
        } catch (IOException e) {
            return Status.CHANGED;
        }
    }

    private static FileTime modified(Path file) {
        try {
            return Files.getLastModifiedTime(file);
        } catch (IOException e) {
            return FileTime.fromMillis(0);
        }
    }
}
