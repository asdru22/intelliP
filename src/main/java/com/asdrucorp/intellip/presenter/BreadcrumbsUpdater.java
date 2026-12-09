package com.asdrucorp.intellip.presenter;

import com.asdrucorp.intellip.language.Breadcrumb;
import com.asdrucorp.intellip.language.LanguageSupport;

import java.util.List;

/**
 * Works out, off the UI thread, where the caret of a text tab is in its structure ({@link LanguageSupport#breadcrumbs})
 * and shows it under the editor. Quick caret moves only work out the last one.
 */
final class BreadcrumbsUpdater {

    private final Debouncer worker;
    private final UiExecutor ui;

    BreadcrumbsUpdater(Debouncer worker, UiExecutor ui) {
        this.worker = worker;
        this.ui = ui;
    }

    /** The tab's caret moved, or its text or language changed. UI thread. */
    void update(TextTab tab) {
        LanguageSupport language = tab.language();
        if (language == null) {
            return;
        }
        String text = tab.text();
        int line = tab.line();
        int column = tab.column();
        EditorView view = tab.view();
        worker.submit(() -> {
            int caret = TextTab.offsetOf(text, line, column);
            List<Breadcrumb> path = caret < 0 ? List.of() : language.breadcrumbs(text, caret);
            ui.execute(() -> view.showBreadcrumbs(path));
        });
    }
}
