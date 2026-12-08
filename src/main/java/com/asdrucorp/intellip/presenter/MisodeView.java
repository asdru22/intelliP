package com.asdrucorp.intellip.presenter;

import com.asdrucorp.intellip.misode.PackMirror;

import java.util.Map;

/**
 * A passive view of misode (misode.github.io), the community generator site, opened at the generator for the file in
 * the editor, next to the editor or instead of it. It renders what it is told and reports the mode the user picks and
 * the JSON the page shows.
 */
public interface MisodeView extends BrowserPageView {

    interface Listener {
        void onModeSelected(EditorMode mode);

        /** The page ({@link #loadPage}) loaded and its generator shows {@code text}, misode's own state before any sync. */
        void onPageReady(String text);

        /** The JSON the page shows changed (an edit in misode, or misode reformatting what it was sent). */
        void onPageTextChanged(String text);

        /** The user opened another page inside misode, whose JSON is not the open file's. */
        void onPageLeft();

        /** The page could not be loaded. */
        void onPageFailed(String message);

        /**
         * The page holds these files below the mirror root ({@link #setMirrorRoot}): path → stamp, null for a file
         * misode wrote itself. The page waits for {@link #sendMirror} with {@code last} before it reports ready.
         */
        void onMirrorState(Map<String, String> stamps);
    }

    void setListener(Listener listener);

    /**
     * The IndexedDB root of the misode project the next pages mirror the project into, or null for no mirror (the
     * page then reports ready without waiting).
     */
    void setMirrorRoot(String rootUri);

    /**
     * Applies one batch of the mirror in the page's storage. With {@code last}, the page also registers and opens
     * {@code project} (unless null) in misode, then reloads when {@code reload} is set or the project list changed,
     * and otherwise goes on to report ready.
     */
    void sendMirror(PackMirror.Batch batch, PackMirror.Project project, boolean last, boolean reload);

    /** Hands {@code text} to the page, as if pasted into misode's output panel. */
    void sendText(String text);
}
