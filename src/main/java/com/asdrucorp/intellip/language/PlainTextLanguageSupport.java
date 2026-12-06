package com.asdrucorp.intellip.language;

import java.util.Collection;
import java.util.List;

/**
 * {@link LanguageSupport} for files that are neither functions nor JSON ({@code .txt}, {@code .md} …): no highlighting,
 * no problems, no completion.
 */
public final class PlainTextLanguageSupport implements LanguageSupport {

    private final LanguageSupport home;
    private final String path;

    /**
     * @param home the support of the active Minecraft version that {@link #forFile} and {@link #withDataPackFiles}
     *             go back to
     */
    public PlainTextLanguageSupport(LanguageSupport home, String path) {
        this.home = home;
        this.path = path;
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

    @Override
    public String description() {
        return home.description();
    }

    @Override
    public LanguageSupport forFile(String otherPath) {
        return home.forFile(otherPath);
    }

    @Override
    public LanguageSupport withDataPackFiles(Collection<String> dataPackFiles) {
        return home.withDataPackFiles(dataPackFiles).forFile(path);
    }

    @Override
    public LanguageSupport withResourcePackFiles(Collection<String> assetFiles) {
        return home.withResourcePackFiles(assetFiles).forFile(path);
    }
}
