package com.asdrucorp.intellip.pixelart;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.OptionalInt;

/**
 * Reads and writes the PNG files the pixel editor opens, with a <em>sidecar</em> per PNG that keeps what a PNG cannot:
 * its layers and its own palette. Saving writes the visible layers drawn together into the PNG, and the sidecar next
 * to it.
 *
 * <p>Sidecars of files inside the project live in {@code <project>/.intellip/pixelart/<path in the project>.json}, so
 * they travel with the project (and its git repository) but never with the packs. Files outside a project use
 * {@code <fallback>/<hash of the absolute path>.json}. The sidecar records a hash of the PNG it was saved with: when the
 * PNG changed elsewhere since, its layers are stale and the file opens as one layer, but its palette still applies.
 */
public final class PixelArtFiles {

    /** The folder below the project root that holds intelliP's own project files. */
    public static final String PROJECT_FOLDER = ".intellip";
    /** The size of an empty PNG file opened in the editor. */
    public static final int NEW_SIZE = 16;
    private static final int FORMAT = 1;

    /** A file's size and modification time, to notice that it changed on disk. */
    public record Stamp(long size, long modified) {
    }

    /** An opened file: the sprite to edit, whether its layers came from the sidecar, and the PNG's stamp. */
    public record Loaded(Sprite sprite, boolean layersRestored, Stamp stamp) {
    }

    /** The sidecar's JSON. */
    private record SidecarJson(int format, String png, int width, int height, int active, List<String> palette,
                               List<LayerJson> layers, SheetJson sheet) {
    }

    /** A sprite sheet's slices; kept even when the PNG changed elsewhere, like the palette. */
    private record SheetJson(String folder, int grid, List<SliceJson> slices) {
    }

    private record SliceJson(int x, int y, int width, int height, String name) {
    }

    private record LayerJson(String name, boolean visible, int opacity, String png) {
    }

    private final PngCodec codec;
    private final Path fallbackFolder;
    private final PaletteLibrary palettes;
    private final Gson gson = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

    /** How PNG files are read and written. */
    public PngCodec codec() {
        return codec;
    }

    public PixelArtFiles(PngCodec codec, Path fallbackFolder) {
        this.codec = codec;
        this.fallbackFolder = fallbackFolder;
        this.palettes = new PaletteLibrary(fallbackFolder.resolve("palettes"));
    }

    /** The named palettes of the project (or of the user, outside a project). */
    public PaletteLibrary palettes() {
        return palettes;
    }

    /** Whether the pixel editor opens {@code file} (a {@code .png}). */
    public static boolean isImage(Path file) {
        Path name = file.getFileName();
        return name != null && name.toString().toLowerCase(Locale.ROOT).endsWith(".png");
    }

    /**
     * Opens {@code png}, with its sidecar's layers and palette when there is one. An empty file opens as a blank
     * {@link #NEW_SIZE}² image.
     *
     * @param root the open project's folder, or null
     */
    public Loaded load(Path root, Path png) throws IOException {
        byte[] bytes = Files.readAllBytes(png);
        Stamp stamp = stamp(png);
        Sprite base = bytes.length == 0 ? Sprite.blank(NEW_SIZE, NEW_SIZE) : Sprite.of(codec.decode(bytes));
        Optional<SidecarJson> sidecar = readSidecar(root, png);
        if (sidecar.isEmpty()) {
            return new Loaded(base, false, stamp);
        }
        SidecarJson json = sidecar.get();
        List<Integer> palette = parsePalette(json.palette());
        Sprite withPalette = (palette.isEmpty() ? base : base.withPalette(palette)).withSheet(parseSheet(json.sheet()));
        boolean fresh = json.png() != null && json.png().equals(hash(bytes)) && json.width() == base.width()
                && json.height() == base.height();
        if (!fresh || json.layers() == null || json.layers().isEmpty()) {
            return new Loaded(withPalette, false, stamp);
        }
        try {
            List<Layer> layers = new ArrayList<>();
            for (LayerJson layer : json.layers()) {
                Pixels pixels = codec.decode(Base64.getDecoder().decode(layer.png()));
                if (pixels.width() != base.width() || pixels.height() != base.height()) {
                    return new Loaded(withPalette, false, stamp);
                }
                layers.add(new Layer(layer.name() == null ? "Layer" : layer.name(), layer.visible(), layer.opacity(),
                        pixels));
            }
            return new Loaded(new Sprite(base.width(), base.height(), layers, json.active(), withPalette.palette(),
                    withPalette.sheet()), true, stamp);
        } catch (IOException | IllegalArgumentException e) {
            return new Loaded(withPalette, false, stamp);
        }
    }

    /**
     * Writes the sprite's visible layers into {@code png} and its layers and palette into the sidecar. Returns the
     * PNG's new stamp.
     */
    public Stamp save(Path root, Path png, Sprite sprite) throws IOException {
        byte[] bytes = codec.encode(sprite.composite());
        Files.write(png, bytes);
        List<LayerJson> layers = new ArrayList<>();
        for (Layer layer : sprite.layers()) {
            layers.add(new LayerJson(layer.name(), layer.visible(), layer.opacity(),
                    Base64.getEncoder().encodeToString(codec.encode(layer.pixels()))));
        }
        SidecarJson json = new SidecarJson(FORMAT, hash(bytes), sprite.width(), sprite.height(), sprite.active(),
                sprite.palette().stream().map(Colors::hex).toList(), layers, sheetJson(sprite.sheet()));
        Path sidecar = sidecar(root, png);
        Files.createDirectories(sidecar.getParent());
        Files.writeString(sidecar, gson.toJson(json), StandardCharsets.UTF_8);
        return stamp(png);
    }

    /**
     * The palette of another PNG, for "copy palette from": its sidecar's palette, else the colors it uses. Empty if
     * the file cannot be read.
     */
    public Optional<List<Integer>> palette(Path root, Path png) {
        try {
            return Optional.of(load(root, png).sprite().palette());
        } catch (IOException | RuntimeException e) {
            return Optional.empty();
        }
    }

    /**
     * Cuts every slice of {@code sheet} out of {@code image} into a PNG of its own (see
     * {@link SpriteSheet#destination}), creating folders on the way and replacing files that are there. Returns the
     * files written. Slices without a destination are skipped.
     */
    public List<Path> cutOut(Path base, Pixels image, SpriteSheet sheet) throws IOException {
        List<Path> written = new ArrayList<>();
        for (Slice slice : sheet.slices()) {
            Optional<Path> file = sheet.destination(base, slice);
            if (file.isEmpty()) {
                continue;
            }
            Files.createDirectories(file.get().getParent());
            Files.write(file.get(), codec.encode(SpriteSheet.cut(image, slice)));
            written.add(file.get());
        }
        return written;
    }

    /**
     * Follows a rename or move made in the IDE: the sidecar of the file, or the sidecars of every file below a folder,
     * move along. Files outside the project keep theirs only when a single file moves. Failures are ignored: the PNG
     * then opens without its layers and palette, as it would after a move outside the IDE.
     */
    public void moved(Path root, Path from, Path to) {
        try {
            if (root != null && from.startsWith(root) && to.startsWith(root)) {
                Path folder = root.resolve(PROJECT_FOLDER).resolve("pixelart");
                Path fromFolder = folder.resolve(root.relativize(from).toString());
                Path toFolder = folder.resolve(root.relativize(to).toString());
                if (Files.isDirectory(fromFolder)) {
                    Files.createDirectories(toFolder.getParent());
                    Files.move(fromFolder, toFolder, StandardCopyOption.REPLACE_EXISTING);
                }
            }
            Path fromSidecar = sidecar(root, from);
            if (Files.isRegularFile(fromSidecar)) {
                Path toSidecar = sidecar(root, to);
                Files.createDirectories(toSidecar.getParent());
                Files.move(fromSidecar, toSidecar, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException | RuntimeException ignored) {
            // The sidecar stays where it was.
        }
    }

    /** The PNG's stamp now, or a stamp no file has when it cannot be read. */
    public Stamp stamp(Path png) {
        try {
            return new Stamp(Files.size(png), Files.getLastModifiedTime(png).toMillis());
        } catch (IOException e) {
            return new Stamp(-1, -1);
        }
    }

    /** Where the sidecar of {@code png} is kept. */
    public Path sidecar(Path root, Path png) {
        Path absolute = png.toAbsolutePath().normalize();
        if (root != null) {
            Path project = root.toAbsolutePath().normalize();
            if (absolute.startsWith(project) && !absolute.equals(project)) {
                return project.resolve(PROJECT_FOLDER).resolve("pixelart")
                        .resolve(project.relativize(absolute) + ".json");
            }
        }
        return fallbackFolder.resolve(hash(absolute.toString().getBytes(StandardCharsets.UTF_8)) + ".json");
    }

    private Optional<SidecarJson> readSidecar(Path root, Path png) {
        Path sidecar = sidecar(root, png);
        if (!Files.isRegularFile(sidecar)) {
            return Optional.empty();
        }
        try {
            SidecarJson json = gson.fromJson(Files.readString(sidecar, StandardCharsets.UTF_8), SidecarJson.class);
            return json == null || json.format() > FORMAT ? Optional.empty() : Optional.of(json);
        } catch (IOException | JsonParseException e) {
            return Optional.empty();
        }
    }

    private static SheetJson sheetJson(SpriteSheet sheet) {
        if (sheet.isEmpty() && sheet.folder().isEmpty() && sheet.grid() == SpriteSheet.DEFAULT_GRID) {
            return null;
        }
        return new SheetJson(sheet.folder(), sheet.grid(), sheet.slices().stream()
                .map(slice -> new SliceJson(slice.x(), slice.y(), slice.width(), slice.height(), slice.name()))
                .toList());
    }

    private static SpriteSheet parseSheet(SheetJson json) {
        if (json == null) {
            return SpriteSheet.EMPTY;
        }
        List<Slice> slices = new ArrayList<>();
        if (json.slices() != null) {
            for (SliceJson slice : json.slices()) {
                if (slice != null && slice.width() > 0 && slice.height() > 0) {
                    slices.add(new Slice(slice.x(), slice.y(), slice.width(), slice.height(), slice.name()));
                }
            }
        }
        return new SpriteSheet(json.folder(), json.grid() <= 0 ? SpriteSheet.DEFAULT_GRID : json.grid(), slices);
    }

    private static List<Integer> parsePalette(List<String> colors) {
        if (colors == null) {
            return List.of();
        }
        List<Integer> result = new ArrayList<>();
        for (String color : colors) {
            OptionalInt parsed = color == null ? OptionalInt.empty() : Colors.parseHex(color);
            parsed.ifPresent(value -> {
                if (!result.contains(value)) {
                    result.add(value);
                }
            });
        }
        return result;
    }

    private static String hash(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-1").digest(bytes));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
