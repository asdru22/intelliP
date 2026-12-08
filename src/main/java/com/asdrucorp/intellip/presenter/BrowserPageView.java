package com.asdrucorp.intellip.presenter;

/**
 * What every passive view of a web page next to the editor (misode, Blockbench) offers: the mode switch in the editor
 * tab's header, progress while the browser engine and the page start, and short messages about the sync.
 */
public interface BrowserPageView {

    /** Shows or hides the mode switch; {@code description} names what the page edits, for its tooltip. */
    void setModeSwitch(boolean visible, String description);

    /** Lays out the editor area and selects {@code mode} in the switch. */
    void showMode(EditorMode mode);

    /**
     * Progress of getting the page on screen. Before the first page, a setup card fills the page's area; after it, a
     * thin bar above the page. {@code percent} is 0 to 100, or negative when unknown.
     */
    void showProgress(String message, int percent);

    void hideProgress();

    /** A message in place of the page, e.g. why it cannot be shown. */
    void showMessage(String message);

    /** A short line above the page, e.g. that the editor's JSON has errors and is not synced; null hides it. */
    void setNotice(String notice);

    /** Shows the page and loads {@code url}; the view's listener hears once the page is up. */
    void loadPage(String url);

    void applyTheme(Theme theme);
}
