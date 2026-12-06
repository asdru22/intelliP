package com.asdrucorp.intellip.pixelart;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.TreeMap;
import java.util.stream.Stream;

/**
 * Named palettes kept with the project ("brass", "oak wood"), to load into any image. They live in
 * {@code <project>/.intellip/palettes/}, so they travel with the project; outside a project in a folder of the user's.
 *
 * <p>A palette is saved as {@code <name>.hex}: one color per line, {@code RRGGBB} or {@code AARRGGBB} when not opaque,
 * which is Lospec's format. GIMP ({@code .gpl}) and Paint.NET ({@code .txt}) palettes dropped into the folder are read
 * too.
 */
public final class PaletteLibrary {

    private static final List<String> EXTENSIONS = List.of(".hex", ".gpl", ".txt");
    /** Characters Windows does not allow in file names, checked on every OS. */
    private static final String FORBIDDEN = "<>:\"/\\|?*";

    private final Path fallbackFolder;

    /** @param fallbackFolder where palettes go when no project is open */
    public PaletteLibrary(Path fallbackFolder) {
        this.fallbackFolder = fallbackFolder;
    }

    /** The folder palettes of {@code root} (the open project, or null) are kept in. */
    public Path folder(Path root) {
        return root == null ? fallbackFolder : root.resolve(PixelArtFiles.PROJECT_FOLDER).resolve("palettes");
    }

    /** The names of the saved palettes, sorted ignoring case. */
    public List<String> names(Path root) {
        TreeMap<String, String> names = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        Path folder = folder(root);
        if (!Files.isDirectory(folder)) {
            return List.of();
        }
        try (Stream<Path> files = Files.list(folder)) {
            files.filter(Files::isRegularFile).forEach(file -> nameOf(file).ifPresent(name -> names.putIfAbsent(name,
                    name)));
        } catch (IOException e) {
            return List.of();
        }
        return List.copyOf(names.values());
    }

    private static Optional<String> nameOf(Path file) {
        String name = file.getFileName().toString();
        String lower = name.toLowerCase(Locale.ROOT);
        return EXTENSIONS.stream().filter(lower::endsWith).findFirst()
                .map(extension -> name.substring(0, name.length() - extension.length()))
                .filter(base -> !base.isEmpty());
    }

    /** The colors of the palette {@code name}; empty when there is none or it cannot be read. */
    public Optional<List<Integer>> load(Path root, String name) {
        Optional<Path> file = file(root, name);
        if (file.isEmpty()) {
            return Optional.empty();
        }
        try {
            List<String> lines = Files.readAllLines(file.get(), StandardCharsets.UTF_8);
            boolean gimp = file.get().getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".gpl");
            List<Integer> colors = gimp ? parseGimp(lines) : parseHexLines(lines);
            return colors.isEmpty() ? Optional.empty() : Optional.of(colors);
        } catch (IOException | RuntimeException e) {
            return Optional.empty();
        }
    }

    /** Writes {@code colors} as the palette {@code name}, replacing a palette of that name. */
    public void save(Path root, String name, List<Integer> colors) throws IOException {
        String error = validate(name);
        if (error != null) {
            throw new IOException(error);
        }
        Path folder = folder(root);
        Files.createDirectories(folder);
        delete(root, name);
        StringBuilder text = new StringBuilder();
        for (int color : colors) {
            text.append(Colors.hex(color).substring(1).toLowerCase(Locale.ROOT)).append('\n');
        }
        Files.writeString(folder.resolve(name.strip() + ".hex"), text, StandardCharsets.UTF_8);
    }

    /** Removes the palette {@code name}; nothing happens when there is none. */
    public void delete(Path root, String name) throws IOException {
        Optional<Path> file = file(root, name);
        while (file.isPresent()) {
            Files.delete(file.get());
            file = file(root, name);
        }
    }

    public boolean exists(Path root, String name) {
        return file(root, name).isPresent();
    }

    /** Why {@code name} cannot name a palette, or null when it can. */
    public static String validate(String name) {
        String stripped = name == null ? "" : name.strip();
        if (stripped.isEmpty()) {
            return "The palette needs a name";
        }
        for (char c : stripped.toCharArray()) {
            if (FORBIDDEN.indexOf(c) >= 0 || c < 32) {
                return "A palette name cannot contain " + (c < 32 ? "control characters" : "'" + c + "'");
            }
        }
        if (stripped.endsWith(".")) {
            return "A palette name cannot end with '.'";
        }
        return null;
    }

    private Optional<Path> file(Path root, String name) {
        if (validate(name) != null) {
            return Optional.empty();
        }
        Path folder = folder(root);
        for (String extension : EXTENSIONS) {
            Path file = folder.resolve(name.strip() + extension);
            if (Files.isRegularFile(file)) {
                return Optional.of(file);
            }
        }
        return Optional.empty();
    }

    /** One color per line ({@code .hex}, Paint.NET's {@code AARRGGBB}); lines starting with {@code ;} are comments. */
    static List<Integer> parseHexLines(List<String> lines) {
        List<Integer> colors = new ArrayList<>();
        for (String line : lines) {
            String text = line.strip();
            if (text.isEmpty() || text.startsWith(";")) {
                continue;
            }
            OptionalInt color = Colors.parseHex(text);
            color.ifPresent(value -> addOnce(colors, value));
        }
        return colors;
    }

    /** GIMP: a header, then {@code R G B name} per line; {@code #} starts a comment. */
    static List<Integer> parseGimp(List<String> lines) {
        List<Integer> colors = new ArrayList<>();
        for (String line : lines) {
            String text = line.strip();
            if (text.isEmpty() || text.startsWith("#") || text.startsWith("GIMP") || text.contains(":")) {
                continue;
            }
            String[] parts = text.split("\\s+");
            if (parts.length < 3) {
                continue;
            }
            try {
                int r = Integer.parseInt(parts[0]);
                int g = Integer.parseInt(parts[1]);
                int b = Integer.parseInt(parts[2]);
                if (r >= 0 && r < 256 && g >= 0 && g < 256 && b >= 0 && b < 256) {
                    addOnce(colors, Colors.argb(255, r, g, b));
                }
            } catch (NumberFormatException ignored) {
                // Not a color line.
            }
        }
        return colors;
    }

    private static void addOnce(List<Integer> colors, int color) {
        if (!colors.contains(color)) {
            colors.add(color);
        }
    }
}
