package com.asdrucorp.intellip.presenter;

import com.asdrucorp.intellip.pixelart.Pixels;
import com.asdrucorp.intellip.pixelart.Selection;

import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * A passive pixel editor for one PNG: the canvas, tools, layers, palette and color panel. It shows what it is told and
 * reports gestures in image pixel coordinates; zoom and panning are its own business.
 */
public interface PixelEditorView extends TabView {

    enum Tool {
        PENCIL, ERASER, FILL, EYEDROPPER, LINE, SELECT, WAND, MOVE,
        /** Draws, picks and moves the slices of a sprite sheet, snapped to its grid. */
        SLICE
    }

    enum Option {
        /** Pencil and eraser strokes drop the corner pixel of every L, for one-pixel-wide lines. */
        PIXEL_PERFECT,
        /** Every dab is mirrored left to right across the image's middle. */
        MIRROR_X,
        /** Every dab is mirrored top to bottom across the image's middle. */
        MIRROR_Y,
        /** The fill bucket and magic wand take only the connected area, not every pixel of that color. */
        CONTIGUOUS
    }

    /** Which color a gesture uses: the left mouse button paints the primary color, the right one the secondary. */
    enum Button {
        PRIMARY, SECONDARY
    }

    /** Keys held during a press. */
    record Modifiers(boolean shift, boolean ctrl, boolean alt) {
        public static final Modifiers NONE = new Modifiers(false, false, false);
    }

    /** One layer as listed: bottom first, like {@code Sprite#layers}. */
    record LayerRow(String name, boolean visible, int opacity) {
    }

    /** The tool and its settings. */
    record ToolState(Tool tool, int brushSize, Set<Option> options) {
    }

    /**
     * The colors: primary and secondary, which of the two the color panel edits, and the palette entry it edits along,
     * or -1.
     */
    record ColorState(int primary, int secondary, Button target, int editingSwatch) {
    }

    /**
     * One slice of a sprite sheet as listed: its rectangle, its name, and the file it becomes (relative to the project
     * when inside it) or, when {@code problem}, why it cannot be cut out.
     */
    record SliceRow(int x, int y, int width, int height, String name, String destination, boolean problem) {
    }

    /**
     * The sprite sheet: its slices, the selected one (or -1), the grid new slices snap to, the destination folder as
     * written and as a path (the project when not chosen, for the folder chooser), and whether the slices panel shows
     * (while the slice tool is active, in place of the color panel).
     */
    record SheetState(List<SliceRow> slices, int selected, int grid, String folder, Path folderPath, boolean shown) {
    }

    interface Listener {
        /** A mouse button went down over pixel {@code (x, y)}, which may be outside the image. */
        void onPress(int x, int y, Button button, Modifiers modifiers);

        void onDrag(int x, int y);

        void onRelease(int x, int y);

        void onToolSelected(Tool tool);

        void onBrushSizeChanged(int size);

        void onOptionChanged(Option option, boolean enabled);

        /**
         * The color panel changed the color it edits. {@code committed} is false while a wheel or slider is dragged and
         * true when it is released or a value is typed.
         */
        void onColorEdited(int argb, boolean committed);

        /** The user picked which of the two colors the color panel edits. */
        void onColorTargetSelected(Button target);

        void onColorsSwapped();

        /** A palette swatch was clicked: it becomes the color of {@code button}. */
        void onSwatchPicked(int index, Button button);

        /** A palette swatch was double-clicked: the color panel edits it. */
        void onSwatchEditRequested(int index);

        /** Adds the primary color to the palette. */
        void onSwatchAdded();

        void onSwatchRemoved(int index);

        void onSwatchMoved(int from, int to);

        void onPaletteSorted();

        /** Adds the image's colors that the palette misses. */
        void onPaletteFromImage();

        /** Replaces the palette with the palette of another PNG. */
        void onPaletteCopied(Path png);

        /** Asks for a name and saves the palette with the project. */
        void onPaletteSaveRequested();

        /** The saved palettes menu is about to open: answer with {@link #showPaletteMenu}. */
        void onPaletteMenuRequested();

        /** Replaces the palette with the saved palette {@code name}. */
        void onPaletteLoaded(String name);

        void onPaletteDeleted(String name);

        void onSliceSelected(int index);

        void onSliceRenamed(int index, String name);

        void onSliceRemoved(int index);

        void onSliceGridChanged(int size);

        /** The destination folder was typed or chosen (absolute paths inside the project become relative). */
        void onSliceFolderChanged(String folder);

        /** Adds a slice for every grid cell with visible pixels that has none. */
        void onSlicesFromGrid();

        /** Writes every slice into its file. */
        void onSlicesCutOut();

        /** The user finished dragging a side column's edge: the widths both columns now have (palette 0: narrowest). */
        void onSidebarsResized(int paletteWidth, int sideWidth);

        void onLayerSelected(int index);

        void onLayerAdded();

        void onLayerDeleted();

        void onLayerDuplicated();

        void onLayerMergedDown();

        void onLayerRenamed(int index, String name);

        void onLayerVisibilityChanged(int index, boolean visible);

        /** {@code committed} is false while the opacity slider is dragged. */
        void onLayerOpacityChanged(int index, int opacity, boolean committed);

        /** Layer {@code from} was dragged to {@code to}, both bottom first. */
        void onLayerMoved(int from, int to);

        void onUndo();

        void onRedo();

        void onSelectAll();

        void onDeselect();

        /** Clears the selected pixels of the active layer, or the whole layer when nothing is selected. */
        void onDeleteSelection();

        void onCopy();

        void onCut();

        /** The clipboard held an image. */
        void onPaste(Pixels image);

        /** Mirrors the selection, or the whole image when nothing is selected. */
        void onFlip(boolean horizontal);

        /**
         * Changes the canvas to {@code width × height}; {@code anchorX} and {@code anchorY} (0 = left/top, 0.5 =
         * middle, 1 = right/bottom) say where the old image goes.
         */
        void onCanvasSize(int width, int height, double anchorX, double anchorY);
    }

    void setListener(Listener listener);

    /** The visible layers drawn together. */
    void showImage(Pixels image);

    /** The selected pixels; empty for none. */
    void showSelection(Selection selection);

    /** The layers, bottom first, and the index of the active one. */
    void showLayers(List<LayerRow> layers, int active);

    /** The palette and which of its colors the image uses. */
    void showPalette(List<Integer> colors, Set<Integer> used);

    void showColors(ColorState colors);

    void showTool(ToolState tool);

    void showUndoRedo(boolean canUndo, boolean canRedo);

    void showSheet(SheetState sheet);

    /** Sizes the side columns: the palette ({@code 0}: as narrow as its swatches allow) and the right-hand one. */
    void setSidebarWidths(int paletteWidth, int sideWidth);

    /** Opens the menu of saved palettes, sorted. */
    void showPaletteMenu(List<String> names);

    /** Asks before something that cannot be undone; true when the user agreed. */
    boolean confirm(String title, String message, String confirmLabel);

    /** Asks for a line of text; empty when cancelled. */
    Optional<String> ask(String title, String message, String initial);

    /** Puts {@code image} on the system clipboard. */
    void copyToClipboard(Pixels image);
}
