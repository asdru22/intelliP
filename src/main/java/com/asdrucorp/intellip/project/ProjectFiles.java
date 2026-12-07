package com.asdrucorp.intellip.project;

import java.io.IOException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * File operations behind the project tree: listing folders in tree order, and creating, renaming, moving, copying
 * and deleting entries with the same naming rules as VS Code's explorer.
 *
 * <p>Names are checked against Windows' rules on every platform, because packs are shared between platforms and
 * Minecraft has to be able to load them anywhere.
 */
public final class ProjectFiles {

    /** Folders first, then names in natural order ({@code file2} before {@code file10}), ignoring case. */
    public static final Comparator<FileEntry> TREE_ORDER = Comparator
            .comparing((FileEntry entry) -> !entry.directory())
            .thenComparing(FileEntry::name, ProjectFiles::compareNatural);

    private static final Pattern RESERVED = Pattern.compile("(?i)(CON|PRN|AUX|NUL|COM[0-9]|LPT[0-9])(\\..*)?");
    private static final String ILLEGAL = "<>:\"|?*";
    private static final int MAX_NAME_LENGTH = 255;

    private final Set<String> excluded;

    /** @param excludedNames file and folder names never shown (e.g. {@code .git}) */
    public ProjectFiles(Collection<String> excludedNames) {
        this.excluded = Set.copyOf(excludedNames);
    }

    /** The children of {@code directory} in {@link #TREE_ORDER}, without excluded names. */
    public List<FileEntry> list(Path directory) throws IOException {
        try (Stream<Path> children = Files.list(directory)) {
            return children
                    .filter(path -> !excluded.contains(path.getFileName().toString()))
                    .map(path -> new FileEntry(path, Files.isDirectory(path)))
                    .sorted(TREE_ORDER)
                    .toList();
        }
    }

    /**
     * The packs among {@code children} (a listing of the project folder): folders with a {@code pack.mcmeta}. A pack
     * with {@code assets/} (or "resource" in its name and no {@code data/}) is a resource pack. Data packs come first.
     */
    public List<PackFolder> findPacks(List<FileEntry> children) {
        List<PackFolder> packs = new ArrayList<>();
        for (FileEntry child : children) {
            Path folder = child.path();
            if (!child.directory() || !Files.isRegularFile(folder.resolve("pack.mcmeta"))) {
                continue;
            }
            boolean resource = Files.isDirectory(folder.resolve("assets")) || !Files.isDirectory(folder.resolve("data"))
                    && child.name().toLowerCase(Locale.ROOT).contains("resource");
            packs.add(new PackFolder(folder, resource ? PackFolder.Kind.RESOURCE : PackFolder.Kind.DATA));
        }
        packs.sort(Comparator.comparing(PackFolder::kind).thenComparing(PackFolder::name, ProjectFiles::compareNatural));
        return packs;
    }

    /**
     * Why {@code input} cannot be created in {@code parent}, or {@code null} if it can. The input may contain
     * {@code /} or {@code \} to create folders on the way; a trailing separator makes the last part a folder.
     */
    public String validateNew(Path parent, String input) {
        List<String> segments = segments(input);
        if (segments.isEmpty()) {
            return "A file or folder name must be provided.";
        }
        String problem = checkSegments(segments);
        if (problem != null) {
            return problem;
        }
        Path current = parent;
        for (int i = 0; i < segments.size(); i++) {
            current = current.resolve(segments.get(i));
            boolean last = i == segments.size() - 1;
            if (last && Files.exists(current, LinkOption.NOFOLLOW_LINKS)) {
                return "A file or folder '" + segments.get(i) + "' already exists at this location.";
            }
            if (!last && Files.exists(current) && !Files.isDirectory(current)) {
                return "'" + segments.get(i) + "' is a file, not a folder.";
            }
        }
        return null;
    }

    /**
     * Creates {@code input} in {@code parent} and returns the path of its last part.
     *
     * @param folder create a folder even without a trailing separator ("New Folder…")
     */
    public Path create(Path parent, String input, boolean folder) throws IOException {
        String problem = validateNew(parent, input);
        if (problem != null) {
            throw new IOException(problem);
        }
        Path target = resolve(parent, segments(input));
        if (folder || endsWithSeparator(input)) {
            Files.createDirectories(target);
        } else {
            Files.createDirectories(target.getParent());
            Files.createFile(target);
        }
        return target;
    }

    /** Why {@code path} cannot be renamed to {@code newName}, or {@code null} if it can (or the name is unchanged). */
    public String validateRename(Path path, String newName) {
        List<String> segments = segments(newName);
        if (segments.isEmpty()) {
            return "A file or folder name must be provided.";
        }
        String problem = checkSegments(segments);
        if (problem != null) {
            return problem;
        }
        Path target = resolve(path.getParent(), segments);
        if (target.toString().equals(path.toString())) {
            return null;
        }
        if (target.startsWith(path) && target.getNameCount() > path.getNameCount()) {
            return "Cannot move '" + path.getFileName() + "' into itself.";
        }
        if (Files.exists(target, LinkOption.NOFOLLOW_LINKS) && !isSameFile(path, target)) {
            return "A file or folder '" + segments.getLast() + "' already exists at this location.";
        }
        return null;
    }

    /** Renames {@code path} and returns its new path. A name with separators moves it into (new) sub folders. */
    public Path rename(Path path, String newName) throws IOException {
        String problem = validateRename(path, newName);
        if (problem != null) {
            throw new IOException(problem);
        }
        Path target = resolve(path.getParent(), segments(newName));
        if (target.toString().equals(path.toString())) {
            return path;
        }
        Files.createDirectories(target.getParent());
        if (Files.exists(target, LinkOption.NOFOLLOW_LINKS)) {
            // Only the case changed on a case-insensitive file system: Files.move would see "the same file" and do
            // nothing, so go through a temporary name.
            Path temporary = path.resolveSibling(path.getFileName() + ".intellip-rename-" + System.nanoTime());
            Files.move(path, temporary);
            Files.move(temporary, target);
        } else {
            Files.move(path, target);
        }
        return target;
    }

    /** Moves {@code source} into the folder {@code targetDirectory} and returns its new path. */
    public Path move(Path source, Path targetDirectory) throws IOException {
        if (targetDirectory.startsWith(source)) {
            throw new IOException("Cannot move '" + source.getFileName() + "' into itself.");
        }
        Path target = targetDirectory.resolve(source.getFileName().toString());
        if (target.equals(source)) {
            return source;
        }
        if (Files.exists(target, LinkOption.NOFOLLOW_LINKS)) {
            throw new FileAlreadyExistsException(target.toString(), null,
                    "a file or folder '" + target.getFileName() + "' already exists in '" + targetDirectory.getFileName() + "'");
        }
        try {
            Files.move(source, target);
        } catch (IOException e) {
            // A folder cannot be moved to another drive in one step: copy it, then delete the original.
            if (!Files.isDirectory(source, LinkOption.NOFOLLOW_LINKS) || Files.exists(target, LinkOption.NOFOLLOW_LINKS)) {
                throw e;
            }
            copyRecursively(source, target);
            delete(source);
        }
        return target;
    }

    /**
     * Copies {@code source} into {@code targetDirectory} and returns the copy. If the name is taken the copy is
     * named like VS Code does: {@code name copy.ext}, {@code name copy 2.ext} …
     */
    public Path copy(Path source, Path targetDirectory) throws IOException {
        Path real = source.toAbsolutePath().normalize();
        if (targetDirectory.toAbsolutePath().normalize().startsWith(real) && Files.isDirectory(real)) {
            throw new IOException("Cannot copy '" + source.getFileName() + "' into itself.");
        }
        Path target = freeName(targetDirectory, source.getFileName().toString(), Files.isDirectory(source));
        copyRecursively(source, target);
        return target;
    }

    /**
     * Deletes a file or a folder with everything in it, permanently. Links inside the folder (symbolic links and
     * Windows junctions) are removed without touching what they point to.
     */
    public void delete(Path path) throws IOException {
        if (isLink(path) || !Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS)) {
            Files.delete(path);
            return;
        }
        Files.walkFileTree(path, new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) throws IOException {
                if (!dir.equals(path) && isLink(dir)) {
                    Files.delete(dir);
                    return FileVisitResult.SKIP_SUBTREE;
                }
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                Files.delete(file);
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult postVisitDirectory(Path dir, IOException failure) throws IOException {
                if (failure != null) {
                    throw failure;
                }
                Files.delete(dir);
                return FileVisitResult.CONTINUE;
            }
        });
    }

    /** Natural, case-insensitive order: runs of digits compare by value. */
    static int compareNatural(String a, String b) {
        int i = 0;
        int j = 0;
        while (i < a.length() && j < b.length()) {
            char ca = a.charAt(i);
            char cb = b.charAt(j);
            if (Character.isDigit(ca) && Character.isDigit(cb)) {
                int endA = digitsEnd(a, i);
                int endB = digitsEnd(b, j);
                String numberA = stripLeadingZeros(a.substring(i, endA));
                String numberB = stripLeadingZeros(b.substring(j, endB));
                int byValue = numberA.length() != numberB.length()
                        ? Integer.compare(numberA.length(), numberB.length())
                        : numberA.compareTo(numberB);
                if (byValue != 0) {
                    return byValue;
                }
                i = endA;
                j = endB;
            } else {
                int byChar = Character.compare(Character.toLowerCase(ca), Character.toLowerCase(cb));
                if (byChar != 0) {
                    return byChar;
                }
                i++;
                j++;
            }
        }
        int byLength = Integer.compare(a.length() - i, b.length() - j);
        return byLength != 0 ? byLength : a.compareTo(b);
    }

    private static int digitsEnd(String s, int start) {
        int end = start;
        while (end < s.length() && Character.isDigit(s.charAt(end))) {
            end++;
        }
        return end;
    }

    private static String stripLeadingZeros(String digits) {
        int start = 0;
        while (start < digits.length() - 1 && digits.charAt(start) == '0') {
            start++;
        }
        return digits.substring(start);
    }

    private static List<String> segments(String input) {
        List<String> segments = new ArrayList<>();
        for (String segment : input.strip().split("[/\\\\]")) {
            if (!segment.isEmpty()) {
                segments.add(segment);
            }
        }
        return segments;
    }

    private static boolean endsWithSeparator(String input) {
        String stripped = input.strip();
        return stripped.endsWith("/") || stripped.endsWith("\\");
    }

    private static String checkSegments(List<String> segments) {
        for (String segment : segments) {
            String problem = checkSegment(segment);
            if (problem != null) {
                return problem;
            }
        }
        return null;
    }

    private static String checkSegment(String name) {
        if (name.equals(".") || name.equals("..")) {
            return "'" + name + "' is not a valid file or folder name.";
        }
        for (int i = 0; i < name.length(); i++) {
            char c = name.charAt(i);
            if (c < 32 || ILLEGAL.indexOf(c) >= 0) {
                return "The name '" + name + "' contains a character that is not allowed: "
                        + (c < 32 ? "a control character" : "'" + c + "'") + ".";
            }
        }
        if (name.endsWith(".") || name.endsWith(" ")) {
            return "The name '" + name + "' cannot end with a period or a space.";
        }
        if (RESERVED.matcher(name).matches()) {
            return "'" + name + "' is a reserved name on Windows.";
        }
        if (name.length() > MAX_NAME_LENGTH) {
            return "The name '" + name.substring(0, 20) + "…' is too long.";
        }
        return null;
    }

    private static Path resolve(Path parent, List<String> segments) {
        Path target = parent;
        for (String segment : segments) {
            try {
                target = target.resolve(segment);
            } catch (InvalidPathException e) {
                throw new IllegalArgumentException("Invalid name: " + segment, e);
            }
        }
        return target;
    }

    private static boolean isSameFile(Path a, Path b) {
        try {
            return Files.isSameFile(a, b);
        } catch (IOException e) {
            return false;
        }
    }

    /** A symbolic link, or a folder that resolves somewhere else (a Windows junction). */
    private static boolean isLink(Path path) throws IOException {
        if (Files.isSymbolicLink(path)) {
            return true;
        }
        Path parent = path.toAbsolutePath().getParent();
        if (parent == null || !Files.isDirectory(path)) {
            return false;
        }
        return !path.toRealPath().equals(parent.toRealPath().resolve(path.getFileName().toString()));
    }

    private static Path freeName(Path directory, String name, boolean isDirectory) {
        Path candidate = directory.resolve(name);
        if (!Files.exists(candidate, LinkOption.NOFOLLOW_LINKS)) {
            return candidate;
        }
        int dot = isDirectory ? -1 : name.lastIndexOf('.');
        String base = dot > 0 ? name.substring(0, dot) : name;
        String extension = dot > 0 ? name.substring(dot) : "";
        for (int n = 1; ; n++) {
            candidate = directory.resolve(base + (n == 1 ? " copy" : " copy " + n) + extension);
            if (!Files.exists(candidate, LinkOption.NOFOLLOW_LINKS)) {
                return candidate;
            }
        }
    }

    private static void copyRecursively(Path source, Path target) throws IOException {
        if (!Files.isDirectory(source)) {
            Files.copy(source, target, StandardCopyOption.COPY_ATTRIBUTES);
            return;
        }
        Files.walkFileTree(source, new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) throws IOException {
                Files.createDirectories(target.resolve(source.relativize(dir).toString()));
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                Files.copy(file, target.resolve(source.relativize(file).toString()), StandardCopyOption.COPY_ATTRIBUTES);
                return FileVisitResult.CONTINUE;
            }
        });
    }
}
