package com.asdrucorp.intellip.presenter;

import com.asdrucorp.intellip.misode.JsonSync;

import java.util.Optional;

/** Reformat File: the language's formatting of the text, applied as the smallest edit so undo and caret survive. */
final class ReformatAction {

    private final StatusSink status;

    ReformatAction(StatusSink status) {
        this.status = status;
    }

    /** Whether the tab's language formats (JSON) and the tab may be changed. */
    boolean canRun(TextTab tab) {
        return !tab.readOnly() && tab.language() != null && tab.language().indentsBlocks();
    }

    void run(TextTab tab) {
        if (tab.readOnly() || tab.language() == null) {
            return;
        }
        String text = tab.text();
        Optional<String> formatted = tab.language().format(text);
        if (formatted.isEmpty()) {
            status.show("Cannot reformat: fix the syntax errors first");
            return;
        }
        JsonSync.edit(text, formatted.get())
                .ifPresent(edit -> tab.view().replaceRange(edit.start(), edit.end(), edit.replacement()));
    }
}
