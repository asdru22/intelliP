package com.asdrucorp.intellip.presenter;

import com.asdrucorp.intellip.language.LanguageSupport;
import com.asdrucorp.intellip.language.OutlineNode;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Drives the {@link OutlineView} (View → Structure): the active file's structure ({@link LanguageSupport#outline}),
 * worked out off the UI thread after edits, and only while the tool window shows. Follows the caret: the row holding it
 * is marked. Choosing a row moves the editor's caret to it.
 */
@Component
public class OutlinePresenter implements OutlineView.Listener, DocumentObserver {

    /** What the structure belongs to: the editor. Called on the UI thread. */
    public interface Host {
        /** The active text tab's language support; empty when no text tab is active. */
        Optional<LanguageSupport> activeLanguage();

        void moveCaret(int offset, boolean focusEditor);
    }

    private final UiExecutor ui;
    private final Debouncer worker;

    private OutlineView view;
    private Host host;
    private boolean shown;
    private Path file;
    private String text = "";
    private int line = 1;
    private int column = 1;
    /** Counts requests, so a result overtaken by a newer one is dropped. */
    private final Latest requests = new Latest();
    private List<OutlineNode> rows = List.of();

    @Autowired
    public OutlinePresenter(UiExecutor ui) {
        this(ui, Debouncer.delayed(Duration.ofMillis(300), "structure"));
    }

    OutlinePresenter(UiExecutor ui, Debouncer worker) {
        this.ui = ui;
        this.worker = worker;
    }

    /** Binds the view. UI thread. */
    public void attach(OutlineView view, Host host) {
        this.view = view;
        this.host = host;
        view.setListener(this);
        view.showEmpty("No file open");
    }

    /** Another document became active ({@code file} null for none or the sample). UI thread. */
    @Override
    public void documentOpened(Path file, String text) {
        this.file = file;
        this.text = text == null ? "" : text;
        update();
    }

    /** The active document's text changed. UI thread. */
    @Override
    public void textChanged(String text) {
        this.text = text;
        update();
    }

    @EventListener
    public void onCaretMoved(EditorEvent.CaretMoved event) {
        caretMoved(event.line(), event.column());
    }

    /** The active document's caret moved (1-based). UI thread. */
    public void caretMoved(int line, int column) {
        this.line = line;
        this.column = column;
        if (shown) {
            markCaret();
        }
    }

    @Override
    public void onShownChanged(boolean shown) {
        this.shown = shown;
        if (shown) {
            update();
        }
    }

    @Override
    public void onRowChosen(OutlineNode row, boolean focusEditor) {
        if (host != null) {
            host.moveCaret(row.start(), focusEditor);
        }
    }

    private void update() {
        int request = requests.next();
        if (view == null || !shown) {
            return;
        }
        Optional<LanguageSupport> language = host.activeLanguage();
        if (language.isEmpty()) {
            rows = List.of();
            view.showEmpty("No file open");
            return;
        }
        LanguageSupport support = language.get();
        String snapshot = text;
        String title = file == null ? "" : String.valueOf(file.getFileName());
        worker.submit(() -> {
            List<OutlineNode> outline = support.outline(snapshot);
            ui.execute(() -> {
                if (!requests.isCurrent(request)) {
                    return;
                }
                rows = outline;
                if (outline.isEmpty()) {
                    view.showEmpty(file != null && isJson(file) ? "Empty file" : "No structure for this file");
                } else {
                    view.showOutline(title, outline);
                    markCaret();
                }
            });
        });
    }

    private static boolean isJson(Path file) {
        String name = String.valueOf(file.getFileName());
        return name.endsWith(".json") || name.endsWith(".mcmeta");
    }

    private void markCaret() {
        int offset = offsetOf(text, line, column);
        if (offset >= 0 && !rows.isEmpty()) {
            view.selectPath(pathAt(rows, offset));
        }
    }

    /** The rows from the top down to the innermost one holding {@code offset}; empty when no row does. */
    static List<OutlineNode> pathAt(List<OutlineNode> rows, int offset) {
        List<OutlineNode> path = new ArrayList<>();
        List<OutlineNode> level = rows;
        boolean found = true;
        while (found) {
            found = false;
            for (OutlineNode row : level) {
                if (row.contains(offset)) {
                    path.add(row);
                    level = row.children();
                    found = true;
                    break;
                }
            }
        }
        return path;
    }

    private static int offsetOf(String text, int line, int column) {
        int offset = 0;
        for (int i = 1; i < line; i++) {
            int newline = text.indexOf('\n', offset);
            if (newline < 0) {
                return -1;
            }
            offset = newline + 1;
        }
        return Math.min(offset + Math.max(0, column - 1), text.length());
    }
}
