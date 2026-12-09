package com.asdrucorp.intellip.presenter;

import com.asdrucorp.intellip.language.DocumentLink;
import com.asdrucorp.intellip.settings.SidebarWidths;

import java.nio.file.Path;

/**
 * What happens in the editor area that other presenters follow: published through {@link EditorEvents} (Spring
 * application events in the IDE) on the UI thread, and received with {@code @EventListener}. Replaces the observers
 * that used to be set on {@link EditorPresenter} one by one.
 */
public sealed interface EditorEvent {

    /** The active tab's caret moved, or another tab became active (1-based line and column). */
    record CaretMoved(int line, int column) implements EditorEvent {
    }

    /** The active tab's problem count (weak warnings not counted); 0 when no tab is open. */
    record ProblemsCounted(int count) implements EditorEvent {
    }

    /** The user activated a link (Ctrl+click): its target should open. */
    record LinkActivated(DocumentLink link) implements EditorEvent {
    }

    /** The user chose New File in the tab menu of a file in {@code folder}. */
    record NewFileRequested(Path folder) implements EditorEvent {
    }

    /** The open files or the active one changed ({@link EditorPresenter#openFiles}). */
    record OpenFilesChanged() implements EditorEvent {
    }

    /**
     * The text of an open file: on each edit and when the file opens or moves in, and with {@code text} null when its
     * tab closes or it moves away (the disk counts again).
     */
    record TextChanged(Path file, String text) implements EditorEvent {
    }

    /** The user dragged the image editor's side columns to new widths (kept for every image tab). */
    record SidebarsResized(SidebarWidths widths) implements EditorEvent {
    }
}
