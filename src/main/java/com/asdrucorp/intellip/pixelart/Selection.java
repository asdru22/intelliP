package com.asdrucorp.intellip.pixelart;

import java.util.BitSet;
import java.util.Optional;

/**
 * The selected pixels of an image: a mask over {@code width × height}, immutable. An empty selection means nothing is
 * selected, so tools work on the whole image.
 */
public final class Selection {

    /** The smallest rectangle around the selected pixels: {@code [x, x + width) × [y, y + height)}. */
    public record Bounds(int x, int y, int width, int height) {
    }

    private final int width;
    private final int height;
    private final BitSet mask;

    private Selection(int width, int height, BitSet mask) {
        this.width = width;
        this.height = height;
        this.mask = mask;
    }

    /** Nothing selected. */
    public static Selection none(int width, int height) {
        return new Selection(width, height, new BitSet());
    }

    public static Selection all(int width, int height) {
        BitSet mask = new BitSet(width * height);
        mask.set(0, width * height);
        return new Selection(width, height, mask);
    }

    /** The rectangle between two corners, both included, clipped to the image. */
    public static Selection rectangle(int width, int height, int x0, int y0, int x1, int y1) {
        BitSet mask = new BitSet(width * height);
        int left = Math.max(0, Math.min(x0, x1));
        int right = Math.min(width - 1, Math.max(x0, x1));
        int top = Math.max(0, Math.min(y0, y1));
        int bottom = Math.min(height - 1, Math.max(y0, y1));
        for (int y = top; y <= bottom; y++) {
            if (left <= right) {
                mask.set(y * width + left, y * width + right + 1);
            }
        }
        return new Selection(width, height, mask);
    }

    /** The non-transparent pixels of {@code pixels}, placed with their top left corner at {@code (x, y)}. */
    public static Selection opaque(int width, int height, Pixels pixels, int x, int y) {
        BitSet mask = new BitSet(width * height);
        for (int py = 0; py < pixels.height(); py++) {
            for (int px = 0; px < pixels.width(); px++) {
                int tx = x + px;
                int ty = y + py;
                if (Colors.alpha(pixels.get(px, py)) != 0 && tx >= 0 && ty >= 0 && tx < width && ty < height) {
                    mask.set(ty * width + tx);
                }
            }
        }
        return new Selection(width, height, mask);
    }

    static Selection ofMask(int width, int height, BitSet mask) {
        return new Selection(width, height, (BitSet) mask.clone());
    }

    public int width() {
        return width;
    }

    public int height() {
        return height;
    }

    public boolean isEmpty() {
        return mask.isEmpty();
    }

    public boolean contains(int x, int y) {
        return x >= 0 && y >= 0 && x < width && y < height && mask.get(y * width + x);
    }

    /** Whether tools may change {@code (x, y)}: it is selected, or nothing is. */
    public boolean allows(int x, int y) {
        return isEmpty() ? x >= 0 && y >= 0 && x < width && y < height : contains(x, y);
    }

    public Optional<Bounds> bounds() {
        if (mask.isEmpty()) {
            return Optional.empty();
        }
        int left = width;
        int top = height;
        int right = -1;
        int bottom = -1;
        for (int i = mask.nextSetBit(0); i >= 0; i = mask.nextSetBit(i + 1)) {
            int x = i % width;
            int y = i / width;
            left = Math.min(left, x);
            right = Math.max(right, x);
            top = Math.min(top, y);
            bottom = Math.max(bottom, y);
        }
        return Optional.of(new Bounds(left, top, right - left + 1, bottom - top + 1));
    }

    public Selection union(Selection other) {
        BitSet result = (BitSet) mask.clone();
        result.or(other.mask);
        return new Selection(width, height, result);
    }

    public Selection minus(Selection other) {
        BitSet result = (BitSet) mask.clone();
        result.andNot(other.mask);
        return new Selection(width, height, result);
    }

    /** The same shape moved by {@code (dx, dy)}; pixels moved out of the image are dropped. */
    public Selection offset(int dx, int dy) {
        BitSet result = new BitSet(width * height);
        for (int i = mask.nextSetBit(0); i >= 0; i = mask.nextSetBit(i + 1)) {
            int x = i % width + dx;
            int y = i / width + dy;
            if (x >= 0 && y >= 0 && x < width && y < height) {
                result.set(y * width + x);
            }
        }
        return new Selection(width, height, result);
    }

    /**
     * The selected pixels of {@code pixels}, cut to the selection's bounds (unselected pixels transparent). Empty when
     * nothing is selected.
     */
    public Optional<Pixels> copyOf(Pixels pixels) {
        return bounds().map(b -> {
            Pixels result = new Pixels(b.width(), b.height());
            for (int y = 0; y < b.height(); y++) {
                for (int x = 0; x < b.width(); x++) {
                    if (contains(b.x() + x, b.y() + y)) {
                        result.set(x, y, pixels.get(b.x() + x, b.y() + y));
                    }
                }
            }
            return result;
        });
    }

    /** Makes the selected pixels of {@code pixels} transparent. */
    public void clear(Pixels pixels) {
        for (int i = mask.nextSetBit(0); i >= 0; i = mask.nextSetBit(i + 1)) {
            pixels.set(i % width, i / width, Colors.TRANSPARENT);
        }
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof Selection selection && selection.width == width && selection.height == height
                && selection.mask.equals(mask);
    }

    @Override
    public int hashCode() {
        return mask.hashCode();
    }
}
