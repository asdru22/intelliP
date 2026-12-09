package com.asdrucorp.intellip.presenter;

import com.asdrucorp.intellip.project.ProjectSearch;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

class SearchPresenterTest {

    @TempDir
    Path root;

    private final FakeView view = new FakeView();
    private final FakeHost host = new FakeHost();
    private final FakeWorkspace workspace = new FakeWorkspace();
    private SearchPresenter presenter;

    @BeforeEach
    void setUp() {
        presenter = new SearchPresenter(new ProjectSearch(List.of(".git")), workspace,
                (file, line, focus) -> host.open(file, line), Runnable::run,
                (message, busy) -> host.showStatus(message), Runnable::run, Runnable::run);
        presenter.attach(view, host, host);
        workspace.root = root;
    }

    private static ProjectSearch.Query plain(String text) {
        return new ProjectSearch.Query(text, false, false, false);
    }

    @Test
    void showsTextResultsWithTheLineTrimmed() throws IOException {
        Files.writeString(root.resolve("f.mcfunction"), "say a\n    say needle\n");
        presenter.onQueryChanged(SearchView.Mode.TEXT, plain("needle"));
        assertThat(view.results).hasSize(1);
        SearchView.Result result = view.results.getFirst();
        assertThat(result.line()).isEqualTo(2);
        assertThat(result.text()).isEqualTo("say needle");
        assertThat(result.text().substring(result.start(), result.end())).isEqualTo("needle");
        assertThat(view.summary).isEqualTo("1 match in 1 file");
    }

    @Test
    void searchesOpenTabsAsTheyAre() throws IOException {
        Path file = root.resolve("f.txt");
        Files.writeString(file, "old");
        host.open.put(file, "typed needle");
        presenter.onQueryChanged(SearchView.Mode.TEXT, plain("needle"));
        assertThat(view.results).hasSize(1);
    }

    @Test
    void reportsAnInvalidRegexAndEmptyQueries() {
        presenter.onQueryChanged(SearchView.Mode.TEXT, new ProjectSearch.Query("(", false, false, true));
        assertThat(view.results).isEmpty();
        assertThat(view.summary).startsWith("Invalid regular expression");
        presenter.onQueryChanged(SearchView.Mode.TEXT, plain(""));
        assertThat(view.summary).isEmpty();
    }

    @Test
    void fileNameModeListsFilesAndClosesOnOpen() throws IOException {
        Files.createDirectories(root.resolve("d"));
        Path file = Files.writeString(root.resolve("d/tick.mcfunction"), "");
        presenter.onQueryChanged(SearchView.Mode.FILES, plain("tick"));
        assertThat(view.results).singleElement().satisfies(result -> {
            assertThat(result.file()).isEqualTo(file);
            assertThat(result.location()).isEqualTo("d");
        });
        presenter.onResultActivated(SearchView.Mode.FILES, view.results.getFirst());
        assertThat(view.closed).isTrue();
        assertThat(host.opened).containsExactly(file + ":0");
    }

    @Test
    void replaceAllChangesClosedFilesOnDiskAndOpenOnesThroughTheEditor() throws IOException {
        Path closed = Files.writeString(root.resolve("a.txt"), "foo foo\r\nfoo");
        Path open = Files.writeString(root.resolve("b.txt"), "foo");
        host.open.put(open, "foo and foo");
        presenter.onReplaceRequested(plain("foo"), "bar");
        assertThat(view.confirmMessage).contains("5 matches in 2 files");
        assertThat(Files.readString(closed)).isEqualTo("bar bar\r\nbar");
        assertThat(host.replaced).containsEntry(open, "bar and bar");
        assertThat(host.status).startsWith("Replaced 5 matches in 2 files");
    }

    @Test
    void replaceAllDoesNothingWhenDeclined() throws IOException {
        Path file = Files.writeString(root.resolve("a.txt"), "foo");
        view.confirmAnswer = false;
        presenter.onReplaceRequested(plain("foo"), "bar");
        assertThat(Files.readString(file)).isEqualTo("foo");
    }

    @Test
    void usagesShowAsGivenAndQueriesDoNotReplaceThem() {
        SearchView.Result usage = new SearchView.Result(root.resolve("a.mcfunction"), "a.mcfunction", 3, "kill @s", 5, 7);
        presenter.showUsages("Usages of tag 'boss'", List.of(usage));
        assertThat(view.title).isEqualTo("Usages of tag 'boss'");
        assertThat(view.results).containsExactly(usage);
        assertThat(view.summary).isEqualTo("1 usage");

        presenter.onQueryChanged(SearchView.Mode.USAGES, plain(""));
        assertThat(view.results).containsExactly(usage);

        presenter.onResultActivated(SearchView.Mode.USAGES, usage);
        assertThat(view.closed).isFalse();
        assertThat(host.opened).hasSize(1);
    }

    private static final class FakeView implements SearchView {
        List<Result> results = new ArrayList<>();
        String summary = "";
        boolean closed;
        boolean confirmAnswer = true;
        String confirmMessage;
        String title;

        @Override
        public void setListener(Listener listener) {
        }

        @Override
        public void show(Mode mode) {
        }

        @Override
        public void close() {
            closed = true;
        }

        @Override
        public void showResults(List<Result> results, String summary) {
            this.results = results;
            this.summary = summary;
        }

        @Override
        public void showUsages(String title, List<Result> results, String summary) {
            this.title = title;
            showResults(results, summary);
        }

        @Override
        public boolean confirm(String title, String message, String confirmLabel) {
            confirmMessage = message;
            return confirmAnswer;
        }

        @Override
        public void applyTheme(Theme theme) {
        }
    }

    private static final class FakeHost implements SearchPresenter.Host, OpenDocuments {
        final Map<Path, String> open = new HashMap<>();
        final Map<Path, String> replaced = new HashMap<>();
        final List<String> opened = new ArrayList<>();
        String status = "";

        @Override
        public List<Path> openFiles() {
            return List.copyOf(open.keySet());
        }

        @Override
        public Optional<String> text(Path file) {
            return Optional.ofNullable(open.get(file));
        }

        @Override
        public boolean replaceText(Path file, String text) {
            replaced.put(file, text);
            return true;
        }

        /** The navigator. */
        void open(Path file, int line) {
            opened.add(file + ":" + line);
        }

        /** The status bar sink. */
        void showStatus(String message) {
            status = message;
        }
    }
}
