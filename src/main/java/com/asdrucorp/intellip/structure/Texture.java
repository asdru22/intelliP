package com.asdrucorp.intellip.structure;

import com.asdrucorp.intellip.pixelart.Pixels;

/**
 * A block texture ready to draw: the first frame of its PNG (animated textures stack frames downwards), as ARGB.
 *
 * @param translucent some pixel is partly transparent (stained glass, ice, water): drawn blended, after the rest
 * @param opaque      every pixel is fully opaque: a full block with only such textures hides its neighbours' faces
 */
public record Texture(int width, int height, int[] argb, boolean translucent, boolean opaque) {

    /** The game's missing texture: magenta and black squares. */
    public static final Texture MISSING = new Texture(2, 2,
            new int[]{0xFFF800F8, 0xFF000000, 0xFF000000, 0xFFF800F8}, false, true);

    /** The first frame of {@code pixels}: the top square when it is a column of square frames. */
    public static Texture of(Pixels pixels) {
        int width = pixels.width();
        int height = pixels.height();
        if (height > width && width > 0 && height % width == 0) {
            height = width;
        }
        int[] argb = new int[width * height];
        System.arraycopy(pixels.argb(), 0, argb, 0, argb.length);
        int partly = 0;
        boolean opaque = true;
        for (int color : argb) {
            int alpha = color >>> 24;
            if (alpha != 255) {
                opaque = false;
                if (alpha != 0) {
                    partly++;
                }
            }
        }
        return new Texture(width, height, argb, partly > 0, opaque);
    }
}
