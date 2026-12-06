package com.asdrucorp.intellip.language;

import java.util.List;

/**
 * Completion proposals for a caret position.
 *
 * @param replaceStart absolute document offset where the replaced text begins (the caret is the end)
 */
public record CompletionResult(int replaceStart, List<CompletionItem> items) {

    public static CompletionResult empty(int caret) {
        return new CompletionResult(caret, List.of());
    }
}
