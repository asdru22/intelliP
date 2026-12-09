package com.asdrucorp.intellip.presenter;

import java.util.concurrent.atomic.AtomicInteger;

/**
 * "Latest request wins": {@link #next} starts a request and makes every earlier one stale, so a slow result of an
 * older one is dropped ({@link #isCurrent}). Thread-safe, so workers may ask too.
 */
public final class Latest {

    private final AtomicInteger counter = new AtomicInteger();

    /** Starts a request: every earlier one becomes stale. */
    public int next() {
        return counter.incrementAndGet();
    }

    /** The newest request, for work that belongs to it without starting a new one. */
    public int current() {
        return counter.get();
    }

    /** Makes every request so far stale. */
    public void invalidate() {
        counter.incrementAndGet();
    }

    /** Whether no request started after {@code request}. */
    public boolean isCurrent(int request) {
        return request == counter.get();
    }
}
