package com.asdrucorp.intellip.pixelart;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** Palette operations on immutable lists of ARGB colors. A palette never holds the same color twice. */
public final class Palette {

    /** At most this many colors are taken from an image. */
    public static final int MAX_FROM_IMAGE = 256;

    private Palette() {
    }

    /** The palette of a blank image: eight grays from black to white. */
    public static List<Integer> grayRamp() {
        List<Integer> colors = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            int level = Math.round(i * 255f / 7);
            colors.add(Colors.argb(255, level, level, level));
        }
        return List.copyOf(colors);
    }

    /** The distinct non-transparent colors of {@code pixels}, sorted ({@link #sorted}), at most {@link #MAX_FROM_IMAGE}. */
    public static List<Integer> fromImage(Pixels pixels) {
        return sorted(List.copyOf(used(pixels, MAX_FROM_IMAGE)));
    }

    /** The distinct non-transparent colors of {@code pixels} in reading order, at most {@code limit}. */
    public static Set<Integer> used(Pixels pixels, int limit) {
        Set<Integer> colors = new LinkedHashSet<>();
        for (int color : pixels.argb()) {
            if (Colors.alpha(color) != 0) {
                colors.add(color);
                if (colors.size() >= limit) {
                    break;
                }
            }
        }
        return colors;
    }

    /**
     * Grays first (dark to light), then colors by hue in twelve 30° bands, each band dark to light, so ramps of one hue
     * sit together.
     */
    public static List<Integer> sorted(List<Integer> colors) {
        return colors.stream().sorted(Comparator
                        .comparingInt(Palette::band)
                        .thenComparingDouble(Colors::luma)
                        .thenComparingInt(Colors::alpha))
                .toList();
    }

    private static int band(int color) {
        Colors.Hsv hsv = Colors.toHsv(color);
        if (hsv.saturation() < 0.12 || hsv.value() < 0.08) {
            return -1;
        }
        return (int) (Colors.normalizeHue(hsv.hue() + 15) / 30);
    }

    /** {@code colors} with {@code color} appended, unless it is already there. */
    public static List<Integer> add(List<Integer> colors, int color) {
        if (colors.contains(color)) {
            return colors;
        }
        List<Integer> result = new ArrayList<>(colors);
        result.add(color);
        return List.copyOf(result);
    }

    /** {@code colors} with every color of {@code more} that is missing appended. */
    public static List<Integer> addAll(List<Integer> colors, Iterable<Integer> more) {
        List<Integer> result = colors;
        for (int color : more) {
            result = add(result, color);
        }
        return result;
    }

    /**
     * {@code colors} with the color at {@code index} replaced. If {@code color} is already elsewhere in the palette,
     * that other entry is dropped so no color appears twice.
     */
    public static List<Integer> set(List<Integer> colors, int index, int color) {
        List<Integer> result = new ArrayList<>(colors);
        result.set(index, color);
        for (int i = result.size() - 1; i >= 0; i--) {
            if (i != index && result.get(i) == color) {
                result.remove(i);
            }
        }
        return List.copyOf(result);
    }

    public static List<Integer> remove(List<Integer> colors, int index) {
        List<Integer> result = new ArrayList<>(colors);
        result.remove(index);
        return List.copyOf(result);
    }

    /** {@code colors} with the color at {@code from} moved to {@code to}. */
    public static List<Integer> move(List<Integer> colors, int from, int to) {
        List<Integer> result = new ArrayList<>(colors);
        Integer color = result.remove(from);
        result.add(Math.clamp(to, 0, result.size()), color);
        return List.copyOf(result);
    }
}
