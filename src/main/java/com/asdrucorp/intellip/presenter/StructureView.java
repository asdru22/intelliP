package com.asdrucorp.intellip.presenter;

import com.asdrucorp.intellip.structure.StructureScene;

/**
 * A passive 3D preview of one structure file ({@code .nbt}): the scene it is handed, turned, zoomed and panned by the
 * mouse (view-local, like scrolling), a palette chooser when the file has several, a slider cutting off layers from the
 * top, and lines of text about the file and the block under the mouse. It reports the user's choices.
 */
public interface StructureView extends TabView {

    interface Listener {
        /** The user picked palette {@code palette} (0 = first). */
        void onPaletteChanged(int palette);

        /** The user moved the layer slider: show only blocks at {@code maxY} or below. */
        void onLayerChanged(int maxY);

        /** The mouse is over the block with this index in the structure's block list, or -1 over none. */
        void onBlockHovered(int block);

        /** The user asked to copy the world's saved structure over this file. */
        void onCopyFromWorldRequested();
    }

    void setListener(Listener listener);

    /** The file is being read: nothing to show yet; {@code message} says what is happening. */
    void showLoading(String message);

    /** The file could not be read; {@code message} says why. */
    void showError(String message);

    /** Shows {@code scene}; {@code resetCamera} looks at it afresh (a new file), else the camera stays (a new cut). */
    void showStructure(StructureScene scene, boolean resetCamera);

    /** How many palettes the file has (the chooser shows from two on) and which one is shown. */
    void setPalettes(int count, int selected);

    /** The layer slider: from 0 to {@code height - 1}, at {@code maxY}. */
    void setLayers(int height, int maxY);

    /** One line about the file: size, blocks, entities … */
    void showDetails(String details);

    /** What the block under the mouse is, or empty. */
    void showHovered(String text);

    /**
     * The Copy from World button: hidden when {@code description} is null (no world structure copies onto this file),
     * else shown with {@code description} as its tooltip, enabled when copying would change the file.
     */
    void setWorldCopy(String description, boolean enabled);
}
