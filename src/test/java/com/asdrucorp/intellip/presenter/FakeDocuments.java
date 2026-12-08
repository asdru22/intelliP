package com.asdrucorp.intellip.presenter;

import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.function.Consumer;

/** The editor's open tabs for presenter tests: a file is open as text while {@link #open} holds it. */
final class FakeDocuments implements OpenDocuments {
    final Map<Path, String> open = new HashMap<>();
    /** Told each text written into an open tab, as the editor's text change would be. */
    private final Consumer<String> replaced;

    FakeDocuments() {
        this(text -> { });
    }

    FakeDocuments(Consumer<String> replaced) {
        this.replaced = replaced;
    }

    @Override
    public Optional<String> text(Path file) {
        return Optional.ofNullable(open.get(file));
    }

    @Override
    public boolean replaceText(Path file, String text) {
        if (!open.containsKey(file)) {
            return false;
        }
        open.put(file, text);
        replaced.accept(text);
        return true;
    }
}
