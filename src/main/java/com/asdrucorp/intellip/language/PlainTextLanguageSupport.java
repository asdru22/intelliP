package com.asdrucorp.intellip.language;

import java.util.List;

/**
 * {@link LanguageSupport} for files that are neither functions nor JSON ({@code .txt}, {@code .md} …): no highlighting,
 * no problems, no completion.
 */
public final class PlainTextLanguageSupport implements LanguageSupport {

    public static final PlainTextLanguageSupport INSTANCE = new PlainTextLanguageSupport();

    private PlainTextLanguageSupport() {
    }

    @Override
    public List<SemanticToken> highlightLine(String line) {
        return List.of();
    }

    @Override
    public List<Diagnostic> diagnose(String text) {
        return List.of();
    }

    @Override
    public CompletionResult complete(String text, int caret) {
        return CompletionResult.empty(caret);
    }
}
