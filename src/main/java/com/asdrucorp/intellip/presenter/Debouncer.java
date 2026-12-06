package com.asdrucorp.intellip.presenter;

import java.time.Duration;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

/** Runs only the last task submitted within a quiet period, on a background thread. */
public interface Debouncer {

    void submit(Runnable task);

    /** A debouncer backed by a single daemon thread. */
    static Debouncer delayed(Duration delay, String threadName) {
        // Lives as long as the debouncer: never closed, the daemon thread ends with the JVM.
        ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor(
                Thread.ofPlatform().name(threadName).daemon(true).factory());
        return new Debouncer() {
            private ScheduledFuture<?> pending;

            @Override
            public synchronized void submit(Runnable task) {
                if (pending != null) {
                    pending.cancel(false);
                }
                pending = scheduler.schedule(task, delay.toMillis(), TimeUnit.MILLISECONDS);
            }
        };
    }
}
