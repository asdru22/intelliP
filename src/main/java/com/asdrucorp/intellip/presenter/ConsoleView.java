package com.asdrucorp.intellip.presenter;

import com.asdrucorp.intellip.gamelog.LogCategory;

import java.util.List;
import java.util.Map;
import java.util.Set;

/** The bottom tool window that shows the running Minecraft session's log, like the Run window of JetBrains IDEs. */
public interface ConsoleView {

    interface Listener {
        /** The user showed or hid a category with its toggle. */
        void onCategoryToggled(LogCategory category, boolean shown);

        /** The text of the filter field changed. */
        void onFilterChanged(String text);

        void onClearRequested();

        void onLinkActivated(ConsoleLine.Link link);

        /** Reload data packs in the running game ({@code /reload}). */
        void onReloadDataPacks();

        /** Reload resource packs in the running game (F3+T). */
        void onReloadResourcePacks();
    }

    enum SessionState {
        /** There is no log: the game has not run with this game directory. */
        NONE,
        /** The game is running. */
        RUNNING,
        /** The log is from a game that has stopped, or has not written anything for a long time. */
        ENDED
    }

    void setListener(Listener listener);

    /** Which category toggles are on. */
    void setShownCategories(Set<LogCategory> shown);

    /** How many entries of each category the session has, shown on the toggles. */
    void setCounts(Map<LogCategory, Integer> counts);

    /** The session indicator, e.g. {@code RUNNING} with "My World · 1.21.10". */
    void setSession(SessionState state, String description);

    /** Replaces every line shown. */
    void setLines(List<ConsoleLine> lines);

    /** Adds lines at the end. */
    void appendLines(List<ConsoleLine> lines);

    /** Opens the tool window if it is hidden. */
    void reveal();

    /**
     * Enables or disables the reload buttons.
     *
     * @param reason why they are disabled, shown as their tooltip; ignored when enabled
     */
    void setReloadsEnabled(boolean enabled, String reason);
}
