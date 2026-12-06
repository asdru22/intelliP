package com.asdrucorp.intellip.presenter;

/** Runs work on the UI thread. Presenters use this instead of touching Swing threading directly. */
@FunctionalInterface
public interface UiExecutor {
    void execute(Runnable task);
}
