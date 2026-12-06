package com.asdrucorp.intellip.presenter;

/** The content of one editor tab: a code editor ({@link EditorView}), the pixel editor ({@link PixelEditorView}),
 * the sound player ({@link SoundView}) or the structure preview ({@link StructureView}). */
public interface TabView {

    void applyTheme(Theme theme);
}
