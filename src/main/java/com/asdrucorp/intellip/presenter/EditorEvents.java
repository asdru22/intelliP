package com.asdrucorp.intellip.presenter;

/**
 * Where the editor area publishes its {@link EditorEvent}s. The IDE's bean is Spring's
 * {@code ApplicationEventPublisher::publishEvent} ({@code app/TabPresenterConfiguration}); tests collect them in a list.
 */
@FunctionalInterface
public interface EditorEvents {
    /** Publishes nothing. */
    EditorEvents NONE = event -> { };

    void publish(EditorEvent event);
}
