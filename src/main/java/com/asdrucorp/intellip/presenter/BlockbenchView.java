package com.asdrucorp.intellip.presenter;

import java.util.Map;

/**
 * A passive view of Blockbench's web app (web.blockbench.net), the 3D model editor, showing the resource pack model
 * open in the editor, next to the editor or instead of it. It renders what it is told and reports the mode the user
 * picks, the model Blockbench holds and the textures painted in it.
 */
public interface BlockbenchView {

    /** How the editor area is laid out: text only, both side by side, or Blockbench only. */
    enum Mode { TEXT, SPLIT, BLOCKBENCH }

    interface Listener {
        void onModeSelected(Mode mode);

        /** Blockbench started and can take models. */
        void onPageReady();

        /** The page could not be loaded. */
        void onPageFailed(String message);

        /** Blockbench loaded the model sent last; {@code text} is the model as Blockbench writes it, before any edit. */
        void onModelLoaded(String text);

        /** Blockbench could not open the model sent last. */
        void onModelFailed(String message);

        /** The model was edited in Blockbench; {@code text} is the whole model as Blockbench writes it. */
        void onModelChanged(String text);

        /** A texture was painted in Blockbench: {@code location} is its resource location, {@code png} its new image. */
        void onTextureChanged(String location, byte[] png);

        /** The user saved inside Blockbench (Ctrl+S). */
        void onSaveRequested();
    }

    void setListener(Listener listener);

    /** Shows or hides the mode switch; {@code description} names the model, for its tooltip. */
    void setModeSwitch(boolean visible, String description);

    /** Lays out the editor area and selects {@code mode} in the switch. */
    void showMode(Mode mode);

    /**
     * Progress of getting Blockbench on screen: a setup card before the first page, a thin bar above the page after
     * it. {@code percent} is 0 to 100, or negative when unknown.
     */
    void showProgress(String message, int percent);

    void hideProgress();

    /** A message in place of the page, e.g. why it cannot be shown. */
    void showMessage(String message);

    /** A short line above the page, e.g. that the editor's JSON has errors; null hides it. */
    void setNotice(String notice);

    /** Shows the page and loads {@code url}; {@link Listener#onPageReady} follows once Blockbench is up. */
    void loadPage(String url);

    /**
     * Opens {@code text} (a Java block or item model) in Blockbench in place of the model it shows, with the
     * {@code textures} found for it (resource location → PNG data URL). {@link Listener#onModelLoaded} follows.
     */
    void loadModel(String name, String text, Map<String, String> textures);

    void applyTheme(Theme theme);
}
