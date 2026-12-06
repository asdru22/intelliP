package com.asdrucorp.intellip.pixelart;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.List;

/** The drawing algorithms of the pixel editor, as pure functions over {@link Pixels}. */
public final class Raster {

    /** A pixel position. */
    public record Point(int x, int y) {
    }

    /** How a brush puts its color down. */
    public enum Paint {
        /** Draw over the pixel, so a translucent color blends with it (pencil, line). */
        BLEND,
        /** Replace the pixel, alpha included (eraser). */
        REPLACE
    }

    /** Which mirrored copies of every dab are drawn too. */
    public record Mirror(boolean x, boolean y) {
        public static final Mirror NONE = new Mirror(false, false);
    }

    private Raster() {
    }

    /** The pixels of the line from {@code (x0, y0)} to {@code (x1, y1)}, both included, in order (Bresenham). */
    public static List<Point> line(int x0, int y0, int x1, int y1) {
        List<Point> points = new ArrayList<>();
        int dx = Math.abs(x1 - x0);
        int dy = -Math.abs(y1 - y0);
        int sx = x0 < x1 ? 1 : -1;
        int sy = y0 < y1 ? 1 : -1;
        int error = dx + dy;
        int x = x0;
        int y = y0;
        while (true) {
            points.add(new Point(x, y));
            if (x == x1 && y == y1) {
                return points;
            }
            int e2 = 2 * error;
            if (e2 >= dy) {
                error += dy;
                x += sx;
            }
            if (e2 <= dx) {
                error += dx;
                y += sy;
            }
        }
    }

    /**
     * {@code path} without repeated points and, when {@code pixelPerfect}, without the corner pixel of every L shape
     * (a point whose neighbors before and after touch diagonally), which gives the one-pixel-wide lines pixel art wants.
     */
    public static List<Point> cleanPath(List<Point> path, boolean pixelPerfect) {
        List<Point> result = new ArrayList<>();
        for (Point point : path) {
            if (!result.isEmpty() && result.getLast().equals(point)) {
                continue;
            }
            result.add(point);
            int n = result.size();
            if (pixelPerfect && n >= 3) {
                Point a = result.get(n - 3);
                Point b = result.get(n - 2);
                Point c = result.get(n - 1);
                boolean corner = (a.x() == b.x() || a.y() == b.y()) && (c.x() == b.x() || c.y() == b.y())
                        && Math.abs(a.x() - c.x()) == 1 && Math.abs(a.y() - c.y()) == 1;
                if (corner) {
                    result.remove(n - 2);
                }
            }
        }
        return result;
    }

    /**
     * Draws {@code points} on {@code target} with a square brush of {@code size} pixels, centered on each point (the
     * extra pixel of even sizes goes up and left). Each pixel is painted once even where dabs overlap, so translucent
     * colors do not build up within a stroke. Only pixels {@code clip} allows change.
     */
    public static void dab(Pixels target, List<Point> points, int size, int color, Paint paint, Mirror mirror,
                           Selection clip) {
        int width = target.width();
        BitSet painted = new BitSet(width * target.height());
        int offset = (size - 1) / 2;
        for (Point point : points) {
            for (Point mirrored : mirrored(point, width, target.height(), mirror)) {
                for (int y = 0; y < size; y++) {
                    for (int x = 0; x < size; x++) {
                        int px = mirrored.x() - offset + x;
                        int py = mirrored.y() - offset + y;
                        if (!target.contains(px, py) || !clip.allows(px, py) || painted.get(py * width + px)) {
                            continue;
                        }
                        painted.set(py * width + px);
                        target.set(px, py, paint == Paint.REPLACE ? color : Colors.over(target.get(px, py), color, 255));
                    }
                }
            }
        }
    }

    private static List<Point> mirrored(Point point, int width, int height, Mirror mirror) {
        List<Point> points = new ArrayList<>(4);
        points.add(point);
        if (mirror.x()) {
            points.add(new Point(width - 1 - point.x(), point.y()));
        }
        if (mirror.y()) {
            points.add(new Point(point.x(), height - 1 - point.y()));
        }
        if (mirror.x() && mirror.y()) {
            points.add(new Point(width - 1 - point.x(), height - 1 - point.y()));
        }
        return points;
    }

    /**
     * The pixels with exactly the color at {@code (x, y)}: the 4-connected area around it when {@code contiguous},
     * else every such pixel of the image. Only pixels {@code clip} allows are included. Empty outside the image.
     */
    public static Selection region(Pixels source, int x, int y, boolean contiguous, Selection clip) {
        int width = source.width();
        int height = source.height();
        BitSet mask = new BitSet(width * height);
        if (!source.contains(x, y) || !clip.allows(x, y)) {
            return Selection.ofMask(width, height, mask);
        }
        int color = source.get(x, y);
        if (!contiguous) {
            for (int py = 0; py < height; py++) {
                for (int px = 0; px < width; px++) {
                    if (source.get(px, py) == color && clip.allows(px, py)) {
                        mask.set(py * width + px);
                    }
                }
            }
            return Selection.ofMask(width, height, mask);
        }
        ArrayDeque<Integer> queue = new ArrayDeque<>();
        queue.add(y * width + x);
        mask.set(y * width + x);
        while (!queue.isEmpty()) {
            int index = queue.poll();
            int px = index % width;
            int py = index / width;
            int[][] neighbors = {{px - 1, py}, {px + 1, py}, {px, py - 1}, {px, py + 1}};
            for (int[] n : neighbors) {
                int nx = n[0];
                int ny = n[1];
                if (source.contains(nx, ny) && !mask.get(ny * width + nx) && source.get(nx, ny) == color
                        && clip.allows(nx, ny)) {
                    mask.set(ny * width + nx);
                    queue.add(ny * width + nx);
                }
            }
        }
        return Selection.ofMask(width, height, mask);
    }

    /** Paints every pixel of {@code area} with {@code color}, replacing it (the fill bucket). */
    public static void fill(Pixels target, Selection area, int color) {
        for (int y = 0; y < target.height(); y++) {
            for (int x = 0; x < target.width(); x++) {
                if (area.contains(x, y)) {
                    target.set(x, y, color);
                }
            }
        }
    }

    /**
     * Mirrors the pixels of {@code target} inside {@code area}'s bounds ({@code horizontal}: left and right swap); with
     * an empty area, the whole image. Only selected pixels move; the selection itself is mirrored the same way.
     */
    public static void flip(Pixels target, Selection area, boolean horizontal) {
        Selection.Bounds bounds = area.bounds()
                .orElse(new Selection.Bounds(0, 0, target.width(), target.height()));
        Pixels source = target.copy();
        boolean all = area.isEmpty();
        if (!all) {
            area.clear(target);
        }
        for (int y = bounds.y(); y < bounds.y() + bounds.height(); y++) {
            for (int x = bounds.x(); x < bounds.x() + bounds.width(); x++) {
                if (!all && !area.contains(x, y)) {
                    continue;
                }
                int fx = horizontal ? bounds.x() + bounds.width() - 1 - (x - bounds.x()) : x;
                int fy = horizontal ? y : bounds.y() + bounds.height() - 1 - (y - bounds.y());
                target.set(fx, fy, source.get(x, y));
            }
        }
    }

    /** {@code area} mirrored inside its own bounds, like {@link #flip} mirrors the pixels. */
    public static Selection flipSelection(Selection area, boolean horizontal) {
        Selection.Bounds b = area.bounds().orElse(null);
        if (b == null) {
            return area;
        }
        BitSet mask = new BitSet(area.width() * area.height());
        for (int y = b.y(); y < b.y() + b.height(); y++) {
            for (int x = b.x(); x < b.x() + b.width(); x++) {
                if (area.contains(x, y)) {
                    int fx = horizontal ? b.x() + b.width() - 1 - (x - b.x()) : x;
                    int fy = horizontal ? y : b.y() + b.height() - 1 - (y - b.y());
                    mask.set(fy * area.width() + fx);
                }
            }
        }
        return Selection.ofMask(area.width(), area.height(), mask);
    }
}
