package com.asdrucorp.intellip.presenter;

import org.springframework.stereotype.Component;

/**
 * The application's {@link StatusSink}: presenters get it injected, and {@link MainPresenter#attach} points it at the
 * main window's status bar. Messages before that are dropped.
 */
@Component
public class StatusLine implements StatusSink {

    private volatile StatusSink target = NONE;

    /** Shows the messages from now on in {@code sink}. */
    void bind(StatusSink sink) {
        this.target = sink;
    }

    @Override
    public void show(String message, boolean busy) {
        target.show(message, busy);
    }
}
