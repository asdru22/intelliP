package com.asdrucorp.intellip.pixelart;

import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * The slices of a sprite sheet: rectangles that are cut out into PNGs of their own, the folder they go to and the grid
 * new slices snap to. Immutable, part of a {@link Sprite} so slicing has undo like painting.
 *
 * @param folder where the slices are written: relative to the project (or to the sheet's folder outside a project),
 *               or absolute; empty when not chosen yet
 * @param grid   the cell size new slices snap to, 1 for none
 */
public record SpriteSheet(String folder, int grid, List<Slice> slices) {

    public static final int DEFAULT_GRID = 16;
    public static final int MAX_GRID = 512;
    public static final SpriteSheet EMPTY = new SpriteSheet("", DEFAULT_GRID, List.of());

    public SpriteSheet {
        folder = folder == null ? "" : folder.strip();
        grid = Math.clamp(grid, 1, MAX_GRID);
        slices = List.copyOf(slices);
    }

    public boolean isEmpty() {
        return slices.isEmpty();
    }

    public SpriteSheet withFolder(String newFolder) {
        return new SpriteSheet(newFolder, grid, slices);
    }

    public SpriteSheet withGrid(int newGrid) {
        return new SpriteSheet(folder, newGrid, slices);
    }

    public SpriteSheet withSlices(List<Slice> newSlices) {
        return new SpriteSheet(folder, grid, newSlices);
    }

    public SpriteSheet withSlice(Slice slice) {
        List<Slice> result = new ArrayList<>(slices);
        result.add(slice);
        return withSlices(result);
    }

    public SpriteSheet withSlice(int index, Slice slice) {
        List<Slice> result = new ArrayList<>(slices);
        result.set(index, slice);
        return withSlices(result);
    }

    public SpriteSheet withoutSlice(int index) {
        List<Slice> result = new ArrayList<>(slices);
        result.remove(index);
        return withSlices(result);
    }

    /** Every slice moved by {@code (dx, dy)}, as when the canvas grows on the left or top. */
    public SpriteSheet offset(int dx, int dy) {
        return withSlices(slices.stream().map(slice -> slice.moved(dx, dy)).toList());
    }

    /** The topmost (last added) slice under pixel {@code (x, y)}, or -1. */
    public int sliceAt(int x, int y) {
        for (int i = slices.size() - 1; i >= 0; i--) {
            if (slices.get(i).contains(x, y)) {
                return i;
            }
        }
        return -1;
    }

    /**
     * The grid cells between the cells of {@code (x0, y0)} and {@code (x1, y1)}, both included, kept inside a
     * {@code width × height} image. Empty when the corners lie entirely outside it.
     */
    public Optional<int[]> cells(int x0, int y0, int x1, int y1, int width, int height) {
        int left = Math.floorDiv(Math.min(x0, x1), grid) * grid;
        int top = Math.floorDiv(Math.min(y0, y1), grid) * grid;
        int right = (Math.floorDiv(Math.max(x0, x1), grid) + 1) * grid;
        int bottom = (Math.floorDiv(Math.max(y0, y1), grid) + 1) * grid;
        left = Math.max(0, left);
        top = Math.max(0, top);
        right = Math.min(width, right);
        bottom = Math.min(height, bottom);
        if (right <= left || bottom <= top) {
            return Optional.empty();
        }
        return Optional.of(new int[]{left, top, right - left, bottom - top});
    }

    /** {@code distance} rounded to whole grid cells. */
    public int snap(int distance) {
        return Math.round((float) distance / grid) * grid;
    }

    /**
     * A slice for every grid cell of {@code image} that holds a visible pixel and that no slice touches yet, row by
     * row, named {@code base_1}, {@code base_2} … with numbers no slice uses.
     */
    public SpriteSheet withFilledCells(Pixels image, String base) {
        SpriteSheet result = this;
        for (int y = 0; y < image.height(); y += grid) {
            for (int x = 0; x < image.width(); x += grid) {
                int w = Math.min(grid, image.width() - x);
                int h = Math.min(grid, image.height() - y);
                if (!hasVisiblePixels(image, x, y, w, h)) {
                    continue;
                }
                int cx = x;
                int cy = y;
                if (result.slices.stream().anyMatch(slice -> slice.intersects(cx, cy, w, h))) {
                    continue;
                }
                result = result.withSlice(new Slice(x, y, w, h, result.freeName(base)));
            }
        }
        return result;
    }

    /** Whether the {@code w × h} region at {@code (x, y)} of {@code image} has a pixel that is not fully transparent. */
    public static boolean hasVisiblePixels(Pixels image, int x, int y, int w, int h) {
        for (int py = y; py < y + h; py++) {
            for (int px = x; px < x + w; px++) {
                if (Colors.alpha(image.get(px, py)) != 0) {
                    return true;
                }
            }
        }
        return false;
    }

    /** {@code base_n} with the first {@code n} no slice is named with. */
    public String freeName(String base) {
        for (int n = 1; ; n++) {
            String name = base + "_" + n;
            if (slices.stream().noneMatch(slice -> slice.name().equals(name))) {
                return name;
            }
        }
    }

    /** The pixels of {@code slice}; parts outside the image are transparent. */
    public static Pixels cut(Pixels image, Slice slice) {
        Pixels result = new Pixels(slice.width(), slice.height());
        for (int y = 0; y < slice.height(); y++) {
            for (int x = 0; x < slice.width(); x++) {
                result.set(x, y, image.get(slice.x() + x, slice.y() + y));
            }
        }
        return result;
    }

    /**
     * The file {@code slice} is written to: its {@link Slice#fileName()} below the folder, itself resolved against
     * {@code base}. Empty when the folder is not chosen, the slice has no name, or the name leaves the folder.
     */
    public Optional<Path> destination(Path base, Slice slice) {
        if (folder.isEmpty() || slice.name().isEmpty()) {
            return Optional.empty();
        }
        try {
            Path target = base.resolve(folder).normalize();
            Path file = target.resolve(slice.fileName().replace('\\', '/')).normalize();
            return file.startsWith(target) && !file.equals(target) ? Optional.of(file) : Optional.empty();
        } catch (InvalidPathException e) {
            return Optional.empty();
        }
    }
}
