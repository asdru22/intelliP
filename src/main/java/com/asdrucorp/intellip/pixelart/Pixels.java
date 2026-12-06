package com.asdrucorp.intellip.pixelart;

import java.util.Arrays;

/**
 * A mutable image: {@code width × height} colors as non-premultiplied ARGB ints, row by row from the top left. Fully
 * transparent pixels are {@code 0}.
 */
public final class Pixels {

    private final int width;
    private final int height;
    private final int[] argb;

    public Pixels(int width, int height) {
        this(width, height, new int[checkedArea(width, height)]);
    }

    /** Wraps {@code argb} (not copied), which must hold exactly {@code width × height} colors. */
    public Pixels(int width, int height, int[] argb) {
        if (argb.length != checkedArea(width, height)) {
            throw new IllegalArgumentException("expected " + width * height + " pixels, got " + argb.length);
        }
        this.width = width;
        this.height = height;
        this.argb = argb;
    }

    private static int checkedArea(int width, int height) {
        if (width <= 0 || height <= 0) {
            throw new IllegalArgumentException("image size must be positive: " + width + "×" + height);
        }
        return Math.multiplyExact(width, height);
    }

    public int width() {
        return width;
    }

    public int height() {
        return height;
    }

    /** The backing array, row by row; changes write through. */
    public int[] argb() {
        return argb;
    }

    public boolean contains(int x, int y) {
        return x >= 0 && y >= 0 && x < width && y < height;
    }

    /** The color at {@code (x, y)}; {@code 0} (transparent) outside the image. */
    public int get(int x, int y) {
        return contains(x, y) ? argb[y * width + x] : 0;
    }

    /** Sets the color at {@code (x, y)}; ignored outside the image. */
    public void set(int x, int y, int color) {
        if (contains(x, y)) {
            argb[y * width + x] = color;
        }
    }

    public void fill(int color) {
        Arrays.fill(argb, color);
    }

    public Pixels copy() {
        return new Pixels(width, height, argb.clone());
    }

    /**
     * Draws {@code source} with its top left corner at {@code (x, y)}: its non-transparent pixels replace the ones
     * under them. Parts outside this image are dropped.
     */
    public void stamp(Pixels source, int x, int y) {
        for (int sy = 0; sy < source.height; sy++) {
            for (int sx = 0; sx < source.width; sx++) {
                int color = source.argb[sy * source.width + sx];
                if (Colors.alpha(color) != 0) {
                    set(x + sx, y + sy, color);
                }
            }
        }
    }

    /** A new image of {@code newWidth × newHeight} with this one drawn at {@code (x, y)}; the rest is transparent. */
    public Pixels resized(int newWidth, int newHeight, int x, int y) {
        Pixels result = new Pixels(newWidth, newHeight);
        for (int sy = 0; sy < height; sy++) {
            for (int sx = 0; sx < width; sx++) {
                result.set(x + sx, y + sy, argb[sy * width + sx]);
            }
        }
        return result;
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof Pixels pixels && pixels.width == width && pixels.height == height
                && Arrays.equals(pixels.argb, argb);
    }

    @Override
    public int hashCode() {
        return 31 * (31 * width + height) + Arrays.hashCode(argb);
    }

    @Override
    public String toString() {
        return "Pixels[" + width + "×" + height + "]";
    }
}
