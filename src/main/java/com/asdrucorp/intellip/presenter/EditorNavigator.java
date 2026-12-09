package com.asdrucorp.intellip.presenter;

import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Path;

/**
 * The application's {@link Navigator}: opens through {@link EditorPresenter} and reveals in {@link ProjectTreePresenter}.
 * Focusing the editor is the main window's job, so {@link MainPresenter#attach} binds it; before that nothing takes focus.
 */
@Component
public class EditorNavigator implements Navigator {

    private final EditorPresenter editor;
    private final ProjectTreePresenter tree;
    private final StatusSink status;
    private volatile Runnable focus = () -> { };

    public EditorNavigator(EditorPresenter editor, ProjectTreePresenter tree, StatusSink status) {
        this.editor = editor;
        this.tree = tree;
        this.status = status;
    }

    /** Focuses the editor area from now on with {@code focus}. */
    void bindFocus(Runnable focus) {
        this.focus = focus;
    }

    @Override
    public void open(Path file, int line, boolean focusEditor) {
        if (!file.equals(editor.currentFile().orElse(null))) {
            try {
                editor.openFile(file);
            } catch (IOException e) {
                status.show("Cannot open " + file.getFileName() + ": " + e.getMessage());
                return;
            }
        }
        tree.reveal(file);
        if (focusEditor) {
            focus.run();
        }
        if (line > 0 && file.equals(editor.currentFile().orElse(null))) {
            editor.goToLine(line);
        }
    }
}
