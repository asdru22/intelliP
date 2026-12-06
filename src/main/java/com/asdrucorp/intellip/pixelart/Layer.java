package com.asdrucorp.intellip.pixelart;

/**
 * One layer of a {@link Sprite}: its pixels, drawn over the layers below it at {@code opacity} (0–255) when visible.
 * A layer's pixels are never changed once it holds them: edits make a new layer with new pixels, so undo history can
 * share the layers an edit did not touch.
 */
public record Layer(String name, boolean visible, int opacity, Pixels pixels) {

    public Layer {
        opacity = Math.clamp(opacity, 0, 255);
    }

    public static Layer of(String name, Pixels pixels) {
        return new Layer(name, true, 255, pixels);
    }

    public Layer withName(String newName) {
        return new Layer(newName, visible, opacity, pixels);
    }

    public Layer withVisible(boolean newVisible) {
        return new Layer(name, newVisible, opacity, pixels);
    }

    public Layer withOpacity(int newOpacity) {
        return new Layer(name, visible, newOpacity, pixels);
    }

    public Layer withPixels(Pixels newPixels) {
        return new Layer(name, visible, opacity, newPixels);
    }
}
