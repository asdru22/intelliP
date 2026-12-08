package com.asdrucorp.intellip.presenter;

/**
 * Marks the time a presenter writes its own edit into a document, so the text change that edit causes is not taken
 * for an outside one and answered a second time. Touched on the UI thread only.
 */
final class ApplyGuard {

    /** An edit to apply while the guard is up. */
    @FunctionalInterface
    interface Edit<T, E extends Exception> {
        T apply() throws E;
    }

    private boolean active;

    /** Whether an edit is being applied right now. */
    boolean active() {
        return active;
    }

    /** Runs {@code edit} with the guard up, and returns what it returns. */
    <T, E extends Exception> T apply(Edit<T, E> edit) throws E {
        boolean outer = active;
        active = true;
        try {
            return edit.apply();
        } finally {
            active = outer;
        }
    }
}
