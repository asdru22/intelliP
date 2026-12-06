package com.asdrucorp.intellip.ui.editor;

import com.asdrucorp.intellip.language.CompletionItem;
import com.asdrucorp.intellip.language.CompletionResult;
import com.asdrucorp.intellip.language.LanguageSupport;
import org.fife.ui.autocomplete.BasicCompletion;
import org.fife.ui.autocomplete.Completion;
import org.fife.ui.autocomplete.CompletionProviderBase;
import org.fife.ui.autocomplete.ParameterizedCompletion;

import javax.swing.text.JTextComponent;
import java.awt.Point;
import java.util.ArrayList;
import java.util.List;

/**
 * Adapts {@link LanguageSupport#complete} to the AutoComplete library. The language support decides
 * where the replaced text starts, so "already entered text" is whatever lies between that offset and the caret.
 */
public final class McFunctionCompletionProvider extends CompletionProviderBase {

    /** A completion that remembers the item it came from (label, detail, kind) for the cell renderer. */
    public static final class McCompletion extends BasicCompletion {
        private final CompletionItem item;

        McCompletion(McFunctionCompletionProvider provider, CompletionItem item) {
            super(provider, item.insertText(), item.detail());
            this.item = item;
        }

        public CompletionItem item() {
            return item;
        }

        @Override
        public String toString() {
            return item.label();
        }
    }

    private volatile LanguageSupport languageSupport;

    public McFunctionCompletionProvider() {
        setAutoActivationRules(true, " @:#~^[,=\"");
    }

    public void setLanguageSupport(LanguageSupport languageSupport) {
        this.languageSupport = languageSupport;
    }

    private CompletionResult compute(JTextComponent component) {
        int caret = component.getCaretPosition();
        LanguageSupport support = languageSupport;
        if (support == null) {
            return CompletionResult.empty(caret);
        }
        return support.complete(component.getText(), caret);
    }

    @Override
    public String getAlreadyEnteredText(JTextComponent component) {
        CompletionResult result = compute(component);
        int caret = component.getCaretPosition();
        int start = Math.min(result.replaceStart(), caret);
        return component.getText().substring(start, caret);
    }

    @Override
    protected List<Completion> getCompletionsImpl(JTextComponent component) {
        List<Completion> completions = new ArrayList<>();
        for (CompletionItem item : compute(component).items()) {
            completions.add(new McCompletion(this, item));
        }
        return completions;
    }

    @Override
    public List<Completion> getCompletionsAt(JTextComponent component, Point point) {
        return List.of();
    }

    @Override
    public List<ParameterizedCompletion> getParameterizedCompletions(JTextComponent component) {
        return null;
    }
}
