package com.asdrucorp.intellip.presenter;

import com.asdrucorp.intellip.git.GitBranch;
import com.asdrucorp.intellip.git.GitChange;
import com.asdrucorp.intellip.git.GitCommit;
import com.asdrucorp.intellip.git.GitStatus;

import java.util.List;
import java.util.Optional;

/**
 * The Git tool window at the bottom of the main window, like the Commit and Git windows of JetBrains IDEs: changed
 * files to commit, a commit message, the history, and the branch widget of the status bar.
 */
public interface GitView {

    interface Listener {
        /** The tool window became visible. */
        void onShown();

        void onRefresh();

        /** The project folder is no repository and the user asked to make it one. */
        void onInitRepository();

        /** Commit the checked files; then push if {@code push}. */
        void onCommit(String message, List<GitChange> changes, boolean push);

        void onPush();

        void onPull();

        void onFetch();

        /** A branch of the branch menu was picked: check it out. */
        void onBranchSelected(GitBranch branch);

        void onNewBranch();

        void onDeleteBranch(GitBranch branch);

        /** Git → New Release…: tag the head and push the tag; the workflow publishes the release. */
        void onNewRelease();

        /** Git → Set Up Release Workflow. */
        void onSetUpWorkflow();

        /** Double-click on a changed file. */
        void onOpenChange(GitChange change);

        void onShowDiff(GitChange change);

        void onRollback(List<GitChange> changes);
    }

    enum State {
        /** No folder is open. */
        NO_PROJECT,
        /** Git cannot be run. */
        NO_GIT,
        /** The project folder is not the top of a repository. */
        NOT_REPOSITORY,
        READY
    }

    /** What the New Release dialog asks: the tag and the release notes (the tag's message). */
    record Release(String tag, String notes) {
    }

    void setListener(Listener listener);

    /** Which page shows; {@code message} explains the states other than {@link State#READY}. */
    void setState(State state, String message);

    /** The branch, how far it is from its upstream, and the changed files (checked ones stay checked). */
    void setStatus(GitStatus status);

    /** Every branch, for the branch menus. */
    void setBranches(List<GitBranch> branches);

    void setHistory(List<GitCommit> commits);

    /** The URL pushes go to, or null for none. */
    void setRemote(String url);

    /** An operation is running ({@code task}, e.g. "Pushing"), or none ({@code null}): buttons are off meanwhile. */
    void setBusy(String task);

    void clearCommitMessage();

    /** Asks for one line of text; blocks until answered. */
    Optional<String> askText(String title, String message, String initial);

    /** Asks for a new release's tag and notes; blocks until answered. */
    Optional<Release> askRelease(String suggestedTag, String lastTag);

    /** Asks a yes/no question; blocks until answered. */
    boolean confirm(String title, String message, String confirmLabel);

    void showError(String title, String message);

    /** Shows a unified diff in a window of its own. */
    void showDiff(String title, String diff);
}
