package com.asdrucorp.intellip.presenter;

/** The updater's part of the main window: Help menu items, the update offer and download progress. */
public interface UpdateView {

    interface Listener {
        /** Help → Check for Updates…. */
        void onCheckForUpdatesRequested();

        /** Help → Check for Updates on Startup was toggled. */
        void onCheckOnStartupChanged(boolean check);
    }

    enum Choice {
        /** Download and install now. */
        UPDATE,
        /** Ask again next time. */
        LATER,
        /** Never offer this version again on startup. */
        SKIP
    }

    /**
     * A newer release.
     *
     * @param current the installed version
     * @param latest  the release's version
     * @param title   the release's title
     * @param notes   its release notes (Markdown), possibly empty
     */
    record Offer(String current, String latest, String title, String notes) {
    }

    void setListener(Listener listener);

    void setCheckOnStartup(boolean check);

    /** Shows the offer; blocks until answered (closing the dialog is {@link Choice#LATER}). */
    Choice askUpdate(Offer offer);

    /** An informational message the user must acknowledge; blocks until closed. */
    void showMessage(String title, String message);

    /** Progress in the status bar; {@code busy=false} hides the progress indicator. */
    void setStatus(String message, boolean busy);
}
