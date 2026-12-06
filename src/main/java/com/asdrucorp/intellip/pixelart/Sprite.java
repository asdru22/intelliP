package com.asdrucorp.intellip.pixelart;

import java.util.ArrayList;
import java.util.List;

/**
 * An image being edited: its layers (bottom first), which one is active, the image's own palette and, for a sprite
 * sheet, its slices. Immutable: every
 * edit returns a new sprite that shares the layers it did not change, so a list of sprites is the undo history.
 */
public record Sprite(int width, int height, List<Layer> layers, int active, List<Integer> palette,
                     SpriteSheet sheet) {

    public Sprite {
        if (layers.isEmpty()) {
            throw new IllegalArgumentException("a sprite needs a layer");
        }
        for (Layer layer : layers) {
            if (layer.pixels().width() != width || layer.pixels().height() != height) {
                throw new IllegalArgumentException("layer " + layer.name() + " is not " + width + "×" + height);
            }
        }
        layers = List.copyOf(layers);
        active = Math.clamp(active, 0, layers.size() - 1);
        palette = List.copyOf(palette);
        sheet = sheet == null ? SpriteSheet.EMPTY : sheet;
    }

    /** A sprite that is no sprite sheet. */
    public Sprite(int width, int height, List<Layer> layers, int active, List<Integer> palette) {
        this(width, height, layers, active, palette, SpriteSheet.EMPTY);
    }

    /** A transparent image with one layer and a gray palette. */
    public static Sprite blank(int width, int height) {
        return new Sprite(width, height, List.of(Layer.of("Layer 1", new Pixels(width, height))), 0, Palette.grayRamp());
    }

    /** {@code pixels} as the only layer, with a palette of its own colors (a gray ramp if it has none). */
    public static Sprite of(Pixels pixels) {
        List<Integer> palette = Palette.fromImage(pixels);
        return new Sprite(pixels.width(), pixels.height(), List.of(Layer.of("Layer 1", pixels)), 0,
                palette.isEmpty() ? Palette.grayRamp() : palette);
    }

    public Layer activeLayer() {
        return layers.get(active);
    }

    /** The visible layers drawn over each other, bottom first: what the PNG holds. */
    public Pixels composite() {
        Pixels result = new Pixels(width, height);
        int[] out = result.argb();
        for (Layer layer : layers) {
            if (!layer.visible() || layer.opacity() == 0) {
                continue;
            }
            int[] in = layer.pixels().argb();
            for (int i = 0; i < out.length; i++) {
                if (in[i] != 0) {
                    out[i] = Colors.over(out[i], in[i], layer.opacity());
                }
            }
        }
        return result;
    }

    public Sprite withActive(int index) {
        return new Sprite(width, height, layers, index, palette, sheet);
    }

    public Sprite withLayer(int index, Layer layer) {
        List<Layer> result = new ArrayList<>(layers);
        result.set(index, layer);
        return new Sprite(width, height, result, active, palette, sheet);
    }

    /** The active layer with new pixels, which the sprite then owns. */
    public Sprite withActivePixels(Pixels pixels) {
        return withLayer(active, activeLayer().withPixels(pixels));
    }

    public Sprite withPalette(List<Integer> colors) {
        return new Sprite(width, height, layers, active, colors, sheet);
    }

    public Sprite withSheet(SpriteSheet newSheet) {
        return new Sprite(width, height, layers, active, palette, newSheet);
    }

    /** A new transparent layer above the active one, which becomes active. */
    public Sprite withNewLayer() {
        return withLayerAbove(Layer.of(freeName("Layer"), new Pixels(width, height)));
    }

    /** A copy of the active layer above it, which becomes active. */
    public Sprite withDuplicatedLayer() {
        Layer source = activeLayer();
        return withLayerAbove(source.withName(freeName(source.name() + " copy")));
    }

    /** {@code layer} inserted above the active one and made active. */
    public Sprite withLayerAbove(Layer layer) {
        List<Layer> result = new ArrayList<>(layers);
        result.add(active + 1, layer);
        return new Sprite(width, height, result, active + 1, palette, sheet);
    }

    /** Without the active layer; the one below it becomes active. The last layer cannot be removed. */
    public Sprite withoutActiveLayer() {
        if (layers.size() == 1) {
            return this;
        }
        List<Layer> result = new ArrayList<>(layers);
        result.remove(active);
        return new Sprite(width, height, result, Math.max(0, active - 1), palette, sheet);
    }

    /** The layer at {@code from} moved to {@code to} (both bottom first); the active layer stays the same layer. */
    public Sprite withLayerMoved(int from, int to) {
        List<Layer> result = new ArrayList<>(layers);
        Layer moved = result.remove(from);
        int target = Math.clamp(to, 0, result.size());
        result.add(target, moved);
        Layer activeLayer = activeLayer();
        int newActive = from == active ? target : indexOfSame(result, activeLayer);
        return new Sprite(width, height, result, newActive, palette, sheet);
    }

    private static int indexOfSame(List<Layer> layers, Layer layer) {
        for (int i = 0; i < layers.size(); i++) {
            if (layers.get(i) == layer) {
                return i;
            }
        }
        return 0;
    }

    /**
     * The active layer drawn into the one below it at its opacity, keeping the lower layer's name and settings. The
     * merged layer becomes active. Nothing happens on the bottom layer.
     */
    public Sprite withActiveMergedDown() {
        if (active == 0) {
            return this;
        }
        Layer top = activeLayer();
        Layer below = layers.get(active - 1);
        Pixels merged = below.pixels().copy();
        if (top.visible()) {
            int[] out = merged.argb();
            int[] in = top.pixels().argb();
            for (int i = 0; i < out.length; i++) {
                out[i] = Colors.over(out[i], in[i], top.opacity());
            }
        }
        List<Layer> result = new ArrayList<>(layers);
        result.set(active - 1, below.withPixels(merged));
        result.remove(active);
        return new Sprite(width, height, result, active - 1, palette, sheet);
    }

    /** Every layer placed at {@code (x, y)} on a canvas of {@code newWidth × newHeight}; the rest is transparent. */
    public Sprite resized(int newWidth, int newHeight, int x, int y) {
        List<Layer> result = layers.stream()
                .map(layer -> layer.withPixels(layer.pixels().resized(newWidth, newHeight, x, y))).toList();
        return new Sprite(newWidth, newHeight, result, active, palette, sheet.offset(x, y));
    }

    /** "Layer 2", "Layer 3" …: {@code base} followed by the first number no layer is named with. */
    private String freeName(String base) {
        if (layers.stream().noneMatch(layer -> layer.name().equals(base)) && !base.equals("Layer")) {
            return base;
        }
        for (int n = 2; ; n++) {
            String name = base + " " + n;
            if (layers.stream().noneMatch(layer -> layer.name().equals(name))) {
                return name;
            }
        }
    }
}
