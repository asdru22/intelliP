package com.asdrucorp.intellip.presenter;

import java.util.concurrent.CompletableFuture;

/**
 * The embedded browser engine views use to show web pages. On first use it is downloaded and installed, which takes a
 * while, so starting it reports progress.
 */
public interface BrowserRuntime {

    enum Stage { LOCATING, DOWNLOADING, EXTRACTING, INSTALLING, STARTING }

    /** Receives progress; {@code percent} is 0 to 100, or negative when unknown. Called on a background thread. */
    @FunctionalInterface
    interface Progress {
        void update(Stage stage, float percent);
    }

    /**
     * Installs the engine if needed and starts it. Completes when views can create browsers; fails if the engine
     * cannot run here. Calling it again returns the same start; {@code progress} replaces the earlier listener.
     */
    CompletableFuture<Void> start(Progress progress);
}
