package com.asdrucorp.intellip.presenter;

/**
 * The status bar's message: progress and problems presenters report ({@code busy} shows its progress indicator).
 * {@link StatusLine} is the application's; tests pass a lambda.
 */
@FunctionalInterface
public interface StatusSink {
    StatusSink NONE = (message, busy) -> { };

    void show(String message, boolean busy);

    default void show(String message) {
        show(message, false);
    }
}
