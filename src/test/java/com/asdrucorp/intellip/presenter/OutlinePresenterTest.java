package com.asdrucorp.intellip.presenter;

import com.asdrucorp.intellip.language.CompletionResult;
import com.asdrucorp.intellip.language.Diagnostic;
import com.asdrucorp.intellip.language.LanguageSupport;
import com.asdrucorp.intellip.language.OutlineNode;
import com.asdrucorp.intellip.language.FallbackGrammar;
import com.asdrucorp.intellip.language.SemanticToken;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

class OutlinePresenterTest {

    private static final String TEXT = """
            {
              "pools": [
                {"rolls": 1}
              ]
            }""";

    private static final class FakeView implements OutlineView {
        Listener listener;
        String empty;
        String title;
        List<OutlineNode> rows;
        List<OutlineNode> selected = List.of();
        int outlines;

        @Override
        public void setListener(Listener listener) {
            this.listener = listener;
        }

        @Override
        public void showEmpty(String message) {
            empty = message;
            rows = null;
        }

        @Override
        public void showOutline(String title, List<OutlineNode> rows) {
            this.title = title;
            this.rows = rows;
            empty = null;
            outlines++;
        }

        @Override
        public void selectPath(List<OutlineNode> path) {
            selected = path;
        }
    }

    private final FakeView view = new FakeView();
    private final OutlinePresenter presenter = new OutlinePresenter(Runnable::run, Runnable::run);
    private Optional<LanguageSupport> language =
            Optional.of(FallbackGrammar.languageSupport().forFile("data/demo/loot_table/chest.json"));
    private final List<String> moves = new ArrayList<>();

    OutlinePresenterTest() {
        presenter.attach(view, new OutlinePresenter.Host() {
            @Override
            public Optional<LanguageSupport> activeLanguage() {
                return language;
            }

            @Override
            public void moveCaret(int offset, boolean focusEditor) {
                moves.add(offset + (focusEditor ? " focus" : ""));
            }
        });
    }

    @Test
    void showsTheActiveFilesStructureOnlyWhileShown() {
        presenter.documentOpened(Path.of("chest.json"), TEXT);
        assertThat(view.outlines).isZero();

        view.listener.onShownChanged(true);

        assertThat(view.title).isEqualTo("chest.json");
        assertThat(view.rows).extracting(OutlineNode::label).containsExactly("pools");
    }

    @Test
    void marksTheRowAtTheCaret() {
        view.listener.onShownChanged(true);
        presenter.documentOpened(Path.of("chest.json"), TEXT);

        presenter.caretMoved(3, 8);

        assertThat(view.selected).extracting(OutlineNode::label).containsExactly("pools", "[0]", "rolls");
    }

    @Test
    void editsAreFollowed() {
        view.listener.onShownChanged(true);
        presenter.documentOpened(Path.of("chest.json"), TEXT);

        presenter.textChanged("{\"a\": 1, \"b\": 2}");

        assertThat(view.rows).extracting(OutlineNode::label).containsExactly("a", "b");
    }

    @Test
    void choosingARowMovesTheCaretToIt() {
        view.listener.onShownChanged(true);
        presenter.documentOpened(Path.of("chest.json"), TEXT);

        view.listener.onRowChosen(view.rows.getFirst(), false);
        view.listener.onRowChosen(view.rows.getFirst(), true);

        assertThat(moves).containsExactly(TEXT.indexOf("\"pools\"") + "", TEXT.indexOf("\"pools\"") + " focus");
    }

    @Test
    void noTextTabOrNoStructureShowsWhy() {
        view.listener.onShownChanged(true);
        presenter.documentOpened(Path.of("tick.mcfunction"), "say hi");
        language = Optional.of(new LanguageSupport() {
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
                return null;
            }

            @Override
            public String description() {
                return "";
            }
        });
        presenter.textChanged("say hi");
        assertThat(view.empty).isEqualTo("No structure for this file");

        language = Optional.empty();
        presenter.documentOpened(null, "");

        assertThat(view.empty).isEqualTo("No file open");
    }
}
