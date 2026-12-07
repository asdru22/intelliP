package com.asdrucorp.intellip.pixelart;

import java.util.Locale;

/**
 * A rectangle of a sprite sheet that is cut out into a PNG of its own: {@code name} is the file it becomes, relative to
 * the sheet's destination folder ({@code .png} added when missing; may hold sub folders, {@code item/sword}).
 */
public record Slice(int x, int y, int width, int height, String name) {

    public Slice {
        if (width <= 0 || height <= 0) {
            throw new IllegalArgumentException("slice size must be positive: " + width + "×" + height);
        }
        name = name == null ? "" : name.strip();
    }

    public boolean contains(int px, int py) {
        return px >= x && py >= y && px < x + width && py < y + height;
    }

    public boolean intersects(int ox, int oy, int ow, int oh) {
        return ox < x + width && x < ox + ow && oy < y + height && y < oy + oh;
    }

    public Slice withName(String newName) {
        return new Slice(x, y, width, height, newName);
    }

    public Slice moved(int dx, int dy) {
        return new Slice(x + dx, y + dy, width, height, name);
    }

    /** The file name the slice is written to: its name with {@code .png} added when it has no extension. */
    public String fileName() {
        String last = name.substring(Math.max(name.lastIndexOf('/'), name.lastIndexOf('\\')) + 1);
        return last.toLowerCase(Locale.ROOT).endsWith(".png") ? name : name + ".png";
    }
}
