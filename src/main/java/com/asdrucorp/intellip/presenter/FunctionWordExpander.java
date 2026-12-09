package com.asdrucorp.intellip.presenter;

import com.asdrucorp.intellip.language.DataPackLayout;
import com.asdrucorp.intellip.language.ExtractFunction;
import com.asdrucorp.intellip.language.LanguageSupport;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;

/**
 * Tab shortcuts in a function argument ({@link LanguageSupport#functionWordAt}): {@code this} becomes the open
 * function's id, and {@code /name} the id of a sibling function (same folder), which is created if missing. The editor
 * shows what Tab would do at the caret as a hint.
 */
final class FunctionWordExpander {

    /** What Tab would do: replace {@code word} with {@code replacement}, creating {@code create} first if not null. */
    private record Expansion(LanguageSupport.Word word, String replacement, Path create) {
    }

    private final StatusSink status;

    FunctionWordExpander(StatusSink status) {
        this.status = status;
    }

    /** Tab was pressed with {@code text} and the caret at {@code caret}: expands the word, or returns false. */
    boolean expand(TextTab tab, String text, int caret) {
        Optional<Expansion> expansion = expansion(tab, text, caret);
        if (expansion.isEmpty()) {
            return false;
        }
        Expansion found = expansion.get();
        if (found.create() != null) {
            try {
                Files.createDirectories(found.create().getParent());
                Files.createFile(found.create());
            } catch (IOException | RuntimeException e) {
                status.show("Could not create " + found.create().getFileName() + ": " + e.getMessage());
                return false;
            }
        }
        EditorView view = tab.view();
        view.showHint(null);
        view.replaceRange(found.word().start(), found.word().end(), found.replacement());
        view.setCaret(found.word().start() + found.replacement().length());
        return true;
    }

    /** Tells the editor what Tab would do at the caret, so it can show it. */
    void showHint(TextTab tab) {
        String text = tab.text();
        int caret = TextTab.offsetOf(text, tab.line(), tab.column());
        EditorView.Hint hint = null;
        if (caret >= 0) {
            hint = expansion(tab, text, caret).map(found -> new EditorView.Hint(found.word().start(),
                    found.word().end(), (found.create() != null ? "Tab: create function " : "Tab: insert ")
                    + found.replacement(), found.create() != null)).orElse(null);
        }
        tab.view().showHint(hint);
    }

    private static Optional<Expansion> expansion(TextTab tab, String text, int caret) {
        Path file = tab.file();
        LanguageSupport language = tab.language();
        if (file == null || language == null) {
            return Optional.empty();
        }
        Optional<LanguageSupport.Word> word = language.functionWordAt(text, caret);
        DataPackLayout layout = tab.layout();
        Optional<DataPackLayout.ResourceFile> own = layout.dataPath(file.toString()).flatMap(layout::locate)
                .filter(resource -> !resource.tag() && DataPackLayout.FUNCTION.equals(resource.kind().id()));
        if (word.isEmpty() || own.isEmpty()) {
            return Optional.empty();
        }
        String id = own.get().id();
        String written = word.get().text();
        if (written.equals("this")) {
            return Optional.of(new Expansion(word.get(), id, null));
        }
        if (!written.startsWith("/") || written.length() < 2 || written.endsWith("/")) {
            return Optional.empty();
        }
        String folder = ExtractFunction.id(ExtractFunction.folderOf(id), "");
        String name = written.substring(1);
        Path sibling = file.resolveSibling(name + own.get().kind().extension());
        return Optional.of(new Expansion(word.get(), folder + name, Files.notExists(sibling) ? sibling : null));
    }
}
