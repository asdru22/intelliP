package com.asdrucorp.intellip.presenter;

import java.util.concurrent.CompletionException;

/**
 * One presenter's use of the browser engine ({@link BrowserRuntime}): starts it on first use, shows its progress in the
 * page's view and the status bar (each stage and whole percent once), and remembers why it cannot run. Touched on the
 * UI thread only, apart from progress, which the engine reports on its own thread.
 */
final class BrowserEngine {

    private enum State { STOPPED, STARTING, READY, FAILED }

    private final BrowserRuntime runtime;
    private final UiExecutor ui;
    private final StatusSink status;
    /** The page's name in messages ("misode", "Blockbench"). */
    private final String page;

    private State state = State.STOPPED;
    private String failure;

    // Progress throttling, touched on the engine's thread.
    private BrowserRuntime.Stage lastStage;
    private int lastPercent = Integer.MIN_VALUE;

    BrowserEngine(BrowserRuntime runtime, UiExecutor ui, StatusSink status, String page) {
        this.runtime = runtime;
        this.ui = ui;
        this.status = status;
        this.page = page;
    }

    /** Whether the engine runs. */
    boolean ready() {
        return state == State.READY;
    }

    /**
     * Runs {@code ready} once the engine runs: right away when it does, else after starting it, with progress shown in
     * {@code view} ({@code ready} should check again whether the page is still wanted). While the engine is starting,
     * the first caller's {@code ready} follows; when it cannot run, {@code view} shows why.
     */
    void whenReady(BrowserPageView view, Runnable ready) {
        switch (state) {
            case STOPPED -> start(view, ready);
            case STARTING -> { }
            case FAILED -> view.showMessage(failure);
            case READY -> ready.run();
        }
    }

    private void start(BrowserPageView view, Runnable ready) {
        state = State.STARTING;
        view.showProgress("Preparing " + page + "…", -1);
        runtime.start((stage, percent) -> progress(view, stage, percent))
                .whenComplete((ignored, error) -> ui.execute(() -> {
                    if (error != null) {
                        Throwable cause = error instanceof CompletionException && error.getCause() != null
                                ? error.getCause() : error;
                        state = State.FAILED;
                        failure = "The browser engine for " + page + " cannot run here: " + cause.getMessage();
                        view.showMessage(failure);
                        status.show(failure, false);
                        return;
                    }
                    state = State.READY;
                    status.show("Browser engine ready", false);
                    ready.run();
                }));
    }

    private void progress(BrowserPageView view, BrowserRuntime.Stage stage, float percent) {
        int rounded = percent < 0 ? -1 : Math.round(Math.min(percent, 100));
        synchronized (this) {
            if (stage == lastStage && rounded == lastPercent) {
                return;
            }
            lastStage = stage;
            lastPercent = rounded;
        }
        String message = switch (stage) {
            case LOCATING -> "Looking for the browser engine…";
            case DOWNLOADING -> "Downloading the browser engine (first use only)…";
            case EXTRACTING -> "Unpacking the browser engine…";
            case INSTALLING -> "Installing the browser engine…";
            case STARTING -> "Starting the browser engine…";
        };
        ui.execute(() -> {
            view.showProgress(message, rounded);
            status.show(rounded >= 0 ? message + " " + rounded + "%" : message, true);
        });
    }
}
