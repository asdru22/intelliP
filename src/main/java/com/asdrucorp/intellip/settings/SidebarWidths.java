package com.asdrucorp.intellip.settings;

/**
 * The widths the user dragged the image editor's side columns to, in (unscaled) pixels.
 *
 * @param palette the palette column left of the canvas; 0 for wide enough for full-size swatches
 * @param side    the column right of the canvas (preview, colors, layers, slices)
 */
public record SidebarWidths(int palette, int side) {

    public static final int MAX_PALETTE = 480;
    public static final int MIN_SIDE = 240;
    public static final int MAX_SIDE = 640;
    public static final SidebarWidths DEFAULT = new SidebarWidths(0, 300);

    public SidebarWidths {
        palette = Math.clamp(palette, 0, MAX_PALETTE);
        side = Math.clamp(side, MIN_SIDE, MAX_SIDE);
    }
}
