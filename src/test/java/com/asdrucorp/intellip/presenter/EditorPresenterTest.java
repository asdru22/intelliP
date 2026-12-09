package com.asdrucorp.intellip.presenter;

import com.asdrucorp.intellip.git.LineChange;
import com.asdrucorp.intellip.language.Breadcrumb;
import com.asdrucorp.intellip.language.CompletionItem;
import com.asdrucorp.intellip.language.Diagnostic;
import com.asdrucorp.intellip.language.DocumentLink;
import com.asdrucorp.intellip.language.FallbackGrammar;
import com.asdrucorp.intellip.language.LanguageSupport;
import com.asdrucorp.intellip.language.Languages;
import com.asdrucorp.intellip.language.LanguagesProvider;
import com.asdrucorp.intellip.language.json.JsonLanguageSupport;
import com.asdrucorp.intellip.minecraft.MinecraftDataChangedEvent;
import com.asdrucorp.intellip.app.ImageIoPngCodec;
import com.asdrucorp.intellip.pixelart.PixelArtFiles;
import com.asdrucorp.intellip.pixelart.Pixels;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.function.UnaryOperator;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class EditorPresenterTest {

    /** Hand-written fake editor: records what the presenter pushes. */
    static final class FakeEditorView implements EditorView {
        Listener listener;
        String title;
        String text;
        LanguageSupport languageSupport;
        List<Diagnostic> diagnostics = List.of();
        List<LineChange> lineChanges = List.of();
        int caret;
        Hint hint;
        boolean wordWrap;
        List<Breadcrumb> breadcrumbs = List.of();

        @Override
        public void showBreadcrumbs(List<Breadcrumb> path) {
            breadcrumbs = path;
        }

        @Override
        public void setListener(Listener listener) {
            this.listener = listener;
        }

        @Override
        public void setText(String text) {
            this.text = text;
        }

        @Override
        public void replaceRange(int start, int end, String replacement) {
            text = text.substring(0, start) + replacement + text.substring(end);
            listener.onTextChanged(text);
        }

        @Override
        public void setLanguageSupport(LanguageSupport languageSupport) {
            this.languageSupport = languageSupport;
        }

        @Override
        public void showDiagnostics(List<Diagnostic> diagnostics) {
            this.diagnostics = diagnostics;
        }

        @Override
        public void showLineChanges(List<LineChange> changes) {
            this.lineChanges = changes;
        }

        @Override
        public void goToLine(int line) {
        }

        @Override
        public void showHint(Hint hint) {
            this.hint = hint;
        }

        @Override
        public void setCaret(int offset) {
            this.caret = offset;
        }

        @Override
        public void setWordWrap(boolean wordWrap) {
            this.wordWrap = wordWrap;
        }

        boolean readOnly;

        @Override
        public void setReadOnly(boolean readOnly) {
            this.readOnly = readOnly;
        }

        @Override
        public void applyTheme(Theme theme) {
        }

        /** What the extraction dialog answers for the proposal it shows; null cancels. */
        UnaryOperator<Extraction> extractionAnswer = proposal -> null;
        Extraction proposedExtraction;
        ExtractionCheck extractionCheck;

        @Override
        public Optional<Extraction> askExtraction(Extraction proposal,
                                                  Function<Extraction, ExtractionCheck> check) {
            proposedExtraction = proposal;
            Extraction answer = extractionAnswer.apply(proposal);
            if (answer != null) {
                extractionCheck = check.apply(answer);
            }
            return Optional.ofNullable(answer);
        }

        /** The user types: the whole new text. */
        void type(String newText) {
            text = newText;
            listener.onTextChanged(newText);
        }
    }

    /** Hand-written fake tab area: keeps the tabs in order and the selected one. */
    static final class FakeTabsView implements EditorTabsView {
        Listener listener;
        /** The text tabs in order. */
        final List<FakeEditorView> tabs = new ArrayList<>();
        /** Every tab in order, images included. */
        final List<TabView> order = new ArrayList<>();
        TabView selected;

        @Override
        public void setListener(Listener listener) {
            this.listener = listener;
        }

        @Override
        public <V extends TabView> V addTab(int index, String name, String tooltip, Class<V> type) {
            TabView tab;
            if (type == EditorView.class) {
                FakeEditorView editor = new FakeEditorView();
                editor.title = name;
                tab = editor;
            } else if (type == PixelEditorView.class) {
                PixelEditorPresenterTest.FakePixelView image = new PixelEditorPresenterTest.FakePixelView();
                image.title = name;
                tab = image;
            } else if (type == SoundView.class) {
                SoundPresenterTest.FakeSoundView sound = new SoundPresenterTest.FakeSoundView();
                sound.title = name;
                tab = sound;
            } else if (type == StructureView.class) {
                StructurePresenterTest.FakeStructureView structure = new StructurePresenterTest.FakeStructureView();
                structure.title = name;
                tab = structure;
            } else {
                throw new IllegalArgumentException("No tab content for " + type.getSimpleName());
            }
            order.add(index, tab);
            tabs.clear();
            order.stream().filter(FakeEditorView.class::isInstance).map(FakeEditorView.class::cast).forEach(tabs::add);
            return type.cast(tab);
        }

        @Override
        public void setTab(TabView tab, String name, String tooltip, boolean deleted) {
            String title = deleted ? name + " (deleted)" : name;
            switch (tab) {
                case FakeEditorView editor -> editor.title = title;
                case SoundPresenterTest.FakeSoundView sound -> sound.title = title;
                case StructurePresenterTest.FakeStructureView structure -> structure.title = title;
                default -> ((PixelEditorPresenterTest.FakePixelView) tab).title = title;
            }
        }

        @Override
        public void selectTab(TabView tab) {
            selected = tab;
        }

        @Override
        public void closeTab(TabView tab) {
            order.remove(tab);
            if (tab instanceof FakeEditorView editor) {
                tabs.remove(editor);
            }
            if (selected == tab) {
                selected = null;
            }
        }

        List<String> titles() {
            return order.stream().map(tab -> tab instanceof FakeEditorView editor ? editor.title
                    : tab instanceof SoundPresenterTest.FakeSoundView sound ? sound.title
                    : tab instanceof StructurePresenterTest.FakeStructureView structure ? structure.title
                    : ((PixelEditorPresenterTest.FakePixelView) tab).title).toList();
        }

        FakeEditorView tab(String title) {
            return tabs.stream().filter(tab -> tab.title.equals(title)).findFirst().orElseThrow();
        }

        PixelEditorPresenterTest.FakePixelView image(String title) {
            return order.stream().filter(PixelEditorPresenterTest.FakePixelView.class::isInstance)
                    .map(PixelEditorPresenterTest.FakePixelView.class::cast)
                    .filter(tab -> tab.title.equals(title)).findFirst().orElseThrow();
        }
    }

    private final Languages fallback = FallbackGrammar.languages();
    private final FakeTabsView tabs = new FakeTabsView();
    /** What the presenter shows in the status bar. */
    private final List<String> messages = new ArrayList<>();
    /** Who follows the editor's events in a test; each test adds what it listens to with {@link #on}. */
    private final List<Consumer<EditorEvent>> listeners = new ArrayList<>();
    private final EditorEvents events = event -> List.copyOf(listeners).forEach(listener -> listener.accept(event));
    private final EditorPresenter presenter = editor(ReadOnlyFiles.NONE, List.of(), Optional::empty);

    /** An editor with the bundled grammar, synchronous threads and the tab kinds given (none: text only). */
    private EditorPresenter editor(ReadOnlyFiles readOnly, List<TabKind> kinds, Supplier<Optional<Path>> root) {
        return new EditorPresenter(() -> fallback, Runnable::run, Runnable::run, Runnable::run,
                (message, busy) -> messages.add(message), root, readOnly, events, kinds);
    }

    /** A text-only editor for tests of other presenters. */
    static EditorPresenter textOnly(LanguagesProvider languages) {
        return new EditorPresenter(languages, Runnable::run, Runnable::run, Runnable::run, StatusSink.NONE,
                Optional::empty, ReadOnlyFiles.NONE, EditorEvents.NONE, List.of());
    }

    /** Calls {@code listener} with every event of {@code type} the editor publishes from now on. */
    private <E extends EditorEvent> void on(Class<E> type, Consumer<E> listener) {
        listeners.add(event -> {
            if (type.isInstance(event)) {
                listener.accept(type.cast(event));
            }
        });
    }

    /** The selected tab's editor. */
    private FakeEditorView editor() {
        return (FakeEditorView) tabs.selected;
    }

    @Test
    void readOnlyFilesAreNeverSaved(@TempDir Path dir) throws IOException {
        Path vanilla = Files.createDirectories(dir.resolve("cache/26.3/vanilla/data/minecraft/recipe"));
        Path recipe = Files.writeString(vanilla.resolve("stick.json"), "{}");
        Path own = Files.writeString(dir.resolve("own.mcfunction"), "say hi");
        EditorPresenter presenter = editor(new ReadOnlyFiles(dir.resolve("cache")), List.of(), Optional::empty);
        presenter.attach(tabs);

        presenter.openFile(recipe);
        assertThat(editor().readOnly).isTrue();
        editor().type("{\"changed\": true}");
        presenter.openFile(own);
        assertThat(editor().readOnly).isFalse();
        assertThat(Files.readString(recipe)).isEqualTo("{}");

        presenter.openFile(recipe);
        assertThatThrownBy(presenter::save).isInstanceOf(IOException.class).hasMessageContaining("read-only");
        assertThat(presenter.saveAll()).isTrue();
        assertThat(Files.readString(recipe)).isEqualTo("{}");
    }

    @Test
    void closeAllSavesAndClosesEveryTab(@TempDir Path dir) throws IOException {
        Path a = Files.writeString(dir.resolve("a.mcfunction"), "say a");
        Path b = Files.writeString(dir.resolve("b.mcfunction"), "say b");
        presenter.attach(tabs);
        presenter.openFile(a);
        presenter.openFile(b);
        editor().type("say changed");

        assertThat(presenter.closeAll()).isTrue();

        assertThat(tabs.titles()).isEmpty();
        assertThat(presenter.openFiles()).isEmpty();
        assertThat(presenter.currentFile()).isEmpty();
        assertThat(Files.readString(b)).isEqualTo("say changed");
    }

    @Test
    void attachOpensTheSampleInItsOwnTab() {
        presenter.attach(tabs);
        assertThat(tabs.listener).isSameAs(presenter);
        assertThat(tabs.titles()).containsExactly("example.mcfunction");
        assertThat(editor().languageSupport).isSameAs(fallback.functions());
        assertThat(editor().text).contains("scoreboard objectives add");
        assertThat(presenter.currentFile()).isEmpty();
    }

    @Test
    void textChangesProduceDiagnosticsAndProblemCount() {
        List<Integer> counts = new ArrayList<>();
        on(EditorEvent.ProblemsCounted.class, event -> counts.add(event.count()));
        presenter.attach(tabs);
        counts.clear();

        editor().type("say ok\nnotacommand");

        assertThat(editor().diagnostics).singleElement()
                .satisfies(d -> assertThat(d.message()).contains("Unknown command"));
        assertThat(counts).containsExactly(1);
    }

    @Test
    void marksLinesChangedSinceTheBaseText(@TempDir Path dir) throws IOException {
        Path file = Files.writeString(dir.resolve("tick.mcfunction"), "say one\nsay two\n");
        presenter.attach(tabs);
        presenter.openFile(file);
        assertThat(editor().lineChanges).isEmpty();

        presenter.setBaseText(file, "say one\nsay 2\n");
        assertThat(editor().lineChanges).containsExactly(
                new LineChange(1, 1, LineChange.Kind.MODIFIED));

        editor().type("""
                say one
                say 2
                say three
                """);
        assertThat(editor().lineChanges).containsExactly(
                new LineChange(2, 1, LineChange.Kind.ADDED));

        presenter.setBaseText(file, null);
        assertThat(editor().lineChanges).isEmpty();
    }

    @Test
    void newGrammarIsPushedToEveryTabAndReanalyzes(@TempDir Path dir) throws IOException {
        Path first = Files.writeString(dir.resolve("first.mcfunction"), "say one");
        Path second = Files.writeString(dir.resolve("second.mcfunction"), "say two");
        presenter.attach(tabs);
        presenter.openFile(first);
        presenter.openFile(second);
        Languages other = FallbackGrammar.languages();

        presenter.onMinecraftDataChanged(new MinecraftDataChangedEvent(other));

        assertThat(tabs.tabs).allSatisfy(tab -> {
            assertThat(tab.languageSupport).isSameAs(other.functions());
            assertThat(tab.diagnostics).isEmpty();
        });
    }

    @Test
    void dataPackFilesExtendCompletionAndSurviveANewGrammar() {
        presenter.attach(tabs);
        String text = "function my_pack:";

        presenter.setDataPackFiles(List.of("my_pack/function/tick.mcfunction"));

        assertThat(editor().languageSupport.complete(text, text.length()).items())
                .extracting(CompletionItem::insertText).containsExactly("my_pack:tick");

        presenter.onMinecraftDataChanged(new MinecraftDataChangedEvent(FallbackGrammar.languages()));

        assertThat(editor().languageSupport.complete(text, text.length()).items())
                .extracting(CompletionItem::insertText).containsExactly("my_pack:tick");
    }

    @Test
    void linkClicksGoToTheLinkObserver() {
        List<DocumentLink> opened = new ArrayList<>();
        on(EditorEvent.LinkActivated.class, event -> opened.add(event.link()));
        presenter.attach(tabs);
        var link = new DocumentLink(9, 21, "my_pack:tick", "my_pack/function/tick.mcfunction");

        editor().listener.onLinkActivated(link);

        assertThat(opened).containsExactly(link);
    }

    @Test
    void tabAfterThisInAFunctionArgumentInsertsTheOpenFunctionId(@TempDir Path dir) throws IOException {
        Path file = functionFile(dir, "my_pack/function/util/math.mcfunction");
        presenter.attach(tabs);
        presenter.openFile(file);
        editor().type("function this");

        assertThat(editor().listener.onTabPressed("function this", 13)).isTrue();

        assertThat(editor().text).isEqualTo("function my_pack:util/math");
        assertThat(editor().caret).isEqualTo(editor().text.length());
    }

    @Test
    void tabAfterSlashNameInsertsAndCreatesASiblingFunction(@TempDir Path dir) throws IOException {
        Path file = functionFile(dir, "my_pack/function/util/math.mcfunction");
        presenter.attach(tabs);
        presenter.openFile(file);
        editor().type("function /blah");

        assertThat(editor().listener.onTabPressed("function /blah", 14)).isTrue();

        assertThat(editor().text).isEqualTo("function my_pack:util/blah");
        assertThat(file.resolveSibling("blah.mcfunction")).exists();
    }

    @Test
    void slashNameShowsAHintThatTabCreatesTheFunction(@TempDir Path dir) throws IOException {
        Path file = functionFile(dir, "my_pack/function/util/math.mcfunction");
        presenter.attach(tabs);
        presenter.openFile(file);
        editor().type("function /blah");

        editor().listener.onCaretMoved(1, 15);

        assertThat(editor().hint).isEqualTo(new EditorView.Hint(9, 14, "Tab: create function my_pack:util/blah", true));
        editor().listener.onCaretMoved(1, 9);
        assertThat(editor().hint).isNull();
    }

    @Test
    void tabElsewhereIsLeftToTheEditor(@TempDir Path dir) throws IOException {
        Path file = functionFile(dir, "my_pack/function/tick.mcfunction");
        presenter.attach(tabs);
        presenter.openFile(file);
        editor().type("say this");

        assertThat(editor().listener.onTabPressed("say this", 8)).isFalse();
        assertThat(editor().text).isEqualTo("say this");
    }

    @Test
    void extractFunctionMovesTheLinesIntoASiblingAndCallsIt(@TempDir Path dir) throws IOException {
        Path file = functionFile(dir, "my_pack/function/util/math.mcfunction");
        presenter.attach(tabs);
        presenter.openFile(file);
        editor().type("""
                say a
                say b
                say c""");
        editor().extractionAnswer = proposal -> proposal;

        assertThat(editor().listener.canExtractFunction()).isTrue();
        editor().listener.onExtractFunction(8, 13);

        assertThat(editor().proposedExtraction)
                .isEqualTo(new EditorView.Extraction("my_pack:util", "extracted", "say b\nsay c"));
        assertThat(editor().extractionCheck.problem()).isNull();
        assertThat(editor().text).isEqualTo("say a\nfunction my_pack:util/extracted");
        assertThat(file.resolveSibling("extracted.mcfunction")).content().isEqualTo("say b\nsay c\n");
    }

    @Test
    void extractFunctionTakesTheChosenNameFolderAndCommands(@TempDir Path dir) throws IOException {
        Path file = functionFile(dir, "my_pack/function/util/math.mcfunction");
        Files.writeString(file.resolveSibling("extracted.mcfunction"), "");
        presenter.attach(tabs);
        presenter.openFile(file);
        editor().type("say a\nsay b");
        editor().extractionAnswer = proposal -> new EditorView.Extraction("other:deep/er", "go", "say b # edited");

        editor().listener.onExtractFunction(6, 6);

        assertThat(editor().proposedExtraction.name()).isEqualTo("extracted_2");
        assertThat(editor().text).isEqualTo("say a\nfunction other:deep/er/go");
        assertThat(dir.resolve("data/other/function/deep/er/go.mcfunction")).content().isEqualTo("say b # edited\n");
    }

    @Test
    void extractFunctionRefusesAnExistingFunctionAndCancelChangesNothing(@TempDir Path dir) throws IOException {
        Path file = functionFile(dir, "my_pack/function/util/math.mcfunction");
        presenter.attach(tabs);
        presenter.openFile(file);
        editor().type("say a");

        editor().extractionAnswer = proposal -> new EditorView.Extraction("my_pack:util", "math", proposal.commands());
        editor().listener.onExtractFunction(0, 5);
        assertThat(editor().extractionCheck.problem()).contains("already exists");

        editor().extractionAnswer = proposal -> null;
        editor().listener.onExtractFunction(0, 5);

        assertThat(editor().text).isEqualTo("say a");
        assertThat(file).content().isEmpty();
    }

    @Test
    void extractFunctionDoesNotApplyOutsideFunctionFiles(@TempDir Path dir) throws IOException {
        Path file = Files.writeString(dir.resolve("notes.mcfunction"), "say a");
        presenter.attach(tabs);
        presenter.openFile(file);

        assertThat(editor().listener.canExtractFunction()).isFalse();
    }

    @Test
    void reformatRewritesJsonFilesOnly(@TempDir Path dir) throws IOException {
        Path json = Files.writeString(dir.resolve("a.json"), "{\"a\":[1,2]}");
        Path function = Files.writeString(dir.resolve("b.mcfunction"), "say a");
        presenter.attach(tabs);
        presenter.openFile(function);
        assertThat(editor().listener.canReformat()).isFalse();

        presenter.openFile(json);
        assertThat(editor().listener.canReformat()).isTrue();
        editor().listener.onReformat();

        assertThat(editor().text).isEqualTo("""
                {
                  "a": [
                    1,
                    2
                  ]
                }""");
    }

    @Test
    void reformatLeavesBrokenJsonAlone(@TempDir Path dir) throws IOException {
        Path json = Files.writeString(dir.resolve("a.json"), "{\"a\":");
        presenter.attach(tabs);
        presenter.openFile(json);

        editor().listener.onReformat();

        assertThat(editor().text).isEqualTo("{\"a\":");
        assertThat(messages).singleElement().satisfies(message -> assertThat(message).startsWith("Cannot reformat"));
    }

    private static Path functionFile(Path dir, String dataPath) throws IOException {
        Path file = dir.resolve("data").resolve(dataPath);
        Files.createDirectories(file.getParent());
        return Files.writeString(file, "");
    }

    @Test
    void caretMovesAreForwarded() {
        List<String> positions = new ArrayList<>();
        on(EditorEvent.CaretMoved.class, event -> positions.add(event.line() + ":" + event.column()));
        presenter.attach(tabs);
        positions.clear();
        editor().listener.onCaretMoved(3, 7);
        assertThat(positions).containsExactly("3:7");
    }

    @Test
    void openingFilesAddsTabsNextToTheActiveOneAndClosesTheSample(@TempDir Path dir) throws IOException {
        Path a = Files.writeString(dir.resolve("a.mcfunction"), "say a");
        Path b = Files.writeString(dir.resolve("b.mcfunction"), "say b");
        Path c = Files.writeString(dir.resolve("c.mcfunction"), "say c");
        presenter.attach(tabs);

        presenter.openFile(a);
        presenter.openFile(b);
        tabs.listener.onTabSelected(tabs.tab("a.mcfunction"));
        presenter.openFile(c);

        assertThat(tabs.titles()).containsExactly("a.mcfunction", "c.mcfunction", "b.mcfunction");
        assertThat(presenter.openFiles()).containsExactly(a, c, b);
        assertThat(editor().text).isEqualTo("say c");
        assertThat(presenter.currentFile()).contains(c);
    }

    @Test
    void openingAnOpenFileSelectsItsTabWithItsEdits(@TempDir Path dir) throws IOException {
        Path a = Files.writeString(dir.resolve("a.json"), "{}");
        Path b = Files.writeString(dir.resolve("b.json"), "{}");
        presenter.attach(tabs);
        presenter.openFile(a);
        presenter.openFile(b);
        editor().type("{\"b\": 1}");

        presenter.openFile(a);

        assertThat(tabs.titles()).containsExactly("a.json", "b.json");
        assertThat(presenter.currentFile()).contains(a);
        assertThat(b).hasContent("{\"b\": 1}");
    }

    @Test
    void theObserversFollowTheActiveTab(@TempDir Path dir) throws IOException {
        Path a = Files.writeString(dir.resolve("a.mcfunction"), "say a");
        Path b = Files.writeString(dir.resolve("b.mcfunction"), "notacommand");
        List<String> events = new ArrayList<>();
        List<Integer> problems = new ArrayList<>();
        List<String> carets = new ArrayList<>();
        presenter.addDocumentObserver(new DocumentObserver() {
            @Override
            public void documentOpened(Path file, String text) {
                events.add("opened " + (file == null ? null : file.getFileName()));
            }

            @Override
            public void textChanged(String text) {
                events.add("text " + text);
            }
        });
        on(EditorEvent.ProblemsCounted.class, event -> problems.add(event.count()));
        on(EditorEvent.CaretMoved.class, event -> carets.add(event.line() + ":" + event.column()));
        presenter.attach(tabs);
        presenter.openFile(a);
        editor().listener.onCaretMoved(1, 4);
        presenter.openFile(b);
        FakeEditorView background = tabs.tab("a.mcfunction");
        events.clear();
        problems.clear();
        carets.clear();

        background.listener.onCaretMoved(1, 2);
        tabs.listener.onTabSelected(background);

        assertThat(events).containsExactly("opened a.mcfunction");
        assertThat(problems).containsExactly(0);
        assertThat(carets).containsExactly("1:2");
        assertThat(presenter.text()).isEqualTo("say a");
    }

    @Test
    void switchingTabsSavesTheModifiedOneFirst(@TempDir Path dir) throws IOException {
        Path first = Files.writeString(dir.resolve("first.mcfunction"), "say one");
        Path second = Files.writeString(dir.resolve("second.mcfunction"), "say two");
        presenter.attach(tabs);

        presenter.openFile(first);
        editor().type("say edited");
        presenter.openFile(second);

        assertThat(first).hasContent("say edited");
        assertThat(editor().text).isEqualTo("say two");
        assertThat(presenter.currentFile()).contains(second);
    }

    @Test
    void unmodifiedFilesAreNotRewritten(@TempDir Path dir) throws IOException {
        Path first = Files.writeString(dir.resolve("first.mcfunction"), "say one");
        Path second = Files.writeString(dir.resolve("second.mcfunction"), "say two");
        presenter.attach(tabs);
        presenter.openFile(first);
        Files.writeString(first, "changed elsewhere");

        presenter.openFile(second);

        assertThat(first).hasContent("changed elsewhere");
    }

    @Test
    void closingATabSavesItAndShowsTheTabActiveBefore(@TempDir Path dir) throws IOException {
        Path a = Files.writeString(dir.resolve("a.mcfunction"), "say a");
        Path b = Files.writeString(dir.resolve("b.mcfunction"), "say b");
        Path c = Files.writeString(dir.resolve("c.mcfunction"), "say c");
        presenter.attach(tabs);
        presenter.openFile(a);
        presenter.openFile(b);
        presenter.openFile(c);
        tabs.listener.onTabSelected(tabs.tab("a.mcfunction"));
        tabs.listener.onTabSelected(tabs.tab("c.mcfunction"));
        editor().type("say edited");

        tabs.listener.onTabCloseRequested(editor());

        assertThat(c).hasContent("say edited");
        assertThat(tabs.titles()).containsExactly("a.mcfunction", "b.mcfunction");
        assertThat(presenter.currentFile()).contains(a);
        assertThat(editor()).isSameAs(tabs.tab("a.mcfunction"));
    }

    @Test
    void closingABackgroundTabKeepsTheActiveOne(@TempDir Path dir) throws IOException {
        Path a = Files.writeString(dir.resolve("a.mcfunction"), "say a");
        Path b = Files.writeString(dir.resolve("b.mcfunction"), "say b");
        List<Integer> changes = new ArrayList<>();
        on(EditorEvent.OpenFilesChanged.class, event -> changes.add(presenter.openFiles().size()));
        presenter.attach(tabs);
        presenter.openFile(a);
        presenter.openFile(b);
        changes.clear();

        tabs.listener.onTabCloseRequested(tabs.tab("a.mcfunction"));

        assertThat(presenter.openFiles()).containsExactly(b);
        assertThat(presenter.currentFile()).contains(b);
        assertThat(changes).containsExactly(1);
    }

    @Test
    void closingTheLastTabLeavesNoDocument(@TempDir Path dir) throws IOException {
        Path a = Files.writeString(dir.resolve("a.mcfunction"), "say a");
        List<String> opened = new ArrayList<>();
        List<Integer> problems = new ArrayList<>();
        presenter.addDocumentObserver(new DocumentObserver() {
            @Override
            public void documentOpened(Path file, String text) {
                opened.add(file + "|" + text);
            }

            @Override
            public void textChanged(String text) {
            }
        });
        on(EditorEvent.ProblemsCounted.class, event -> problems.add(event.count()));
        presenter.attach(tabs);
        presenter.openFile(a);
        opened.clear();
        problems.clear();

        tabs.listener.onCloseAllRequested();

        assertThat(tabs.tabs).isEmpty();
        assertThat(opened).containsExactly("null|");
        assertThat(problems).containsExactly(0);
        assertThat(presenter.currentFile()).isEmpty();
        assertThat(presenter.text()).isEmpty();
        assertThat(presenter.activeTitle()).isEmpty();
        assertThat(presenter.save()).isEmpty();
        presenter.replaceText("{}");
        presenter.goToLine(3);
    }

    @Test
    void closeOthersKeepsOnlyThatTab(@TempDir Path dir) throws IOException {
        Path a = Files.writeString(dir.resolve("a.mcfunction"), "say a");
        Path b = Files.writeString(dir.resolve("b.mcfunction"), "say b");
        Path c = Files.writeString(dir.resolve("c.mcfunction"), "say c");
        presenter.attach(tabs);
        presenter.openFile(a);
        presenter.openFile(b);
        presenter.openFile(c);

        tabs.listener.onCloseOthersRequested(tabs.tab("b.mcfunction"));

        assertThat(tabs.titles()).containsExactly("b.mcfunction");
        assertThat(presenter.currentFile()).contains(b);
    }

    @Test
    void draggingATabReordersTheOpenFilesAndNewTabsOpenRightOfTheActiveOne(@TempDir Path dir) throws IOException {
        Path a = Files.writeString(dir.resolve("a.mcfunction"), "say a");
        Path b = Files.writeString(dir.resolve("b.mcfunction"), "say b");
        Path c = Files.writeString(dir.resolve("c.mcfunction"), "say c");
        Path d = Files.writeString(dir.resolve("d.mcfunction"), "say d");
        presenter.attach(tabs);
        presenter.openFile(a);
        presenter.openFile(b);
        presenter.openFile(c);

        tabs.listener.onTabMoved(tabs.tab("c.mcfunction"), 0);
        assertThat(presenter.openFiles()).containsExactly(c, a, b);

        presenter.openFile(a);
        presenter.openFile(d);
        assertThat(presenter.openFiles()).containsExactly(c, a, d, b);
    }

    @Test
    void newFileFromATabMenuAsksForTheFilesFolder(@TempDir Path dir) throws IOException {
        Path a = Files.writeString(dir.resolve("a.mcfunction"), "say a");
        List<Path> asked = new ArrayList<>();
        on(EditorEvent.NewFileRequested.class, event -> asked.add(event.folder()));
        presenter.attach(tabs);
        presenter.openFile(a);

        tabs.listener.onNewFileRequested(tabs.tab("a.mcfunction"));

        assertThat(asked).containsExactly(dir);
    }

    @Test
    void aTabThatCannotBeSavedStaysOpen(@TempDir Path dir) throws IOException {
        Path folder = Files.createDirectories(dir.resolve("folder"));
        Path a = Files.writeString(folder.resolve("a.mcfunction"), "say a");
        presenter.attach(tabs);
        presenter.openFile(a);
        editor().type("say edited");
        // A folder where the file was: writing it fails.
        Files.delete(a);
        Files.createDirectory(a);

        tabs.listener.onTabCloseRequested(editor());

        assertThat(tabs.titles()).containsExactly("a.mcfunction");
        assertThat(messages).singleElement().satisfies(message -> assertThat(message).startsWith("Could not save a.mcfunction"));
    }

    @Test
    void binaryFilesAreRefusedAndTheOpenFileStays(@TempDir Path dir) throws IOException {
        Path text = Files.writeString(dir.resolve("a.mcfunction"), "say one");
        Path binary = Files.write(dir.resolve("house.dat"), new byte[]{(byte) 0x4F, 0x67, 0x67, 0x53, 0, 0});
        presenter.attach(tabs);
        presenter.openFile(text);

        assertThatThrownBy(() -> presenter.openFile(binary)).hasMessageContaining("binary");
        assertThat(presenter.currentFile()).contains(text);
        assertThat(tabs.titles()).containsExactly("a.mcfunction");
    }

    @Test
    void followsMovesOfOpenFilesAndTheirFolders(@TempDir Path dir) throws IOException {
        Path old = Files.createDirectories(dir.resolve("old"));
        Path file = Files.writeString(old.resolve("a.mcfunction"), "say one");
        Path other = Files.writeString(old.resolve("b.mcfunction"), "say two");
        presenter.attach(tabs);
        presenter.openFile(file);
        presenter.openFile(other);

        assertThat(presenter.fileMoved(dir.resolve("old"), dir.resolve("new"))).isTrue();
        assertThat(presenter.openFiles()).containsExactly(dir.resolve("new/a.mcfunction"), dir.resolve("new/b.mcfunction"));
        assertThat(presenter.currentFile()).contains(dir.resolve("new/b.mcfunction"));
        assertThat(presenter.fileMoved(dir.resolve("other"), dir.resolve("x"))).isFalse();
    }

    @Test
    void aDeletedFileIsMarkedAndNotRecreatedWhenSwitching(@TempDir Path dir) throws IOException {
        Path first = Files.writeString(dir.resolve("first.mcfunction"), "say one");
        Path second = Files.writeString(dir.resolve("second.mcfunction"), "say two");
        presenter.attach(tabs);
        presenter.openFile(first);
        editor().type("say edited");
        Files.delete(first);

        assertThat(presenter.fileDeleted(first)).isTrue();
        assertThat(presenter.activeTitle()).contains("first.mcfunction (deleted)");
        presenter.openFile(second);
        tabs.listener.onTabCloseRequested(tabs.tab("first.mcfunction (deleted)"));

        assertThat(first).doesNotExist();
        assertThat(tabs.titles()).containsExactly("second.mcfunction");
    }

    @Test
    void jsonFilesGetJsonSupportNotCommands(@TempDir Path dir) throws IOException {
        Path data = Files.createDirectories(dir.resolve("data/demo/loot_table"));
        Path json = Files.writeString(data.resolve("chest.json"), "{\"pools\": [],}");
        presenter.attach(tabs);

        presenter.openFile(json);

        assertThat(editor().languageSupport).isInstanceOf(JsonLanguageSupport.class);
        assertThat(editor().diagnostics).singleElement()
                .satisfies(d -> assertThat(d.message()).contains("Trailing comma"));
    }

    @Test
    void caretMovesShowWhereTheCaretIsInAJsonFile(@TempDir Path dir) throws IOException {
        Path data = Files.createDirectories(dir.resolve("data/demo/loot_table"));
        Path json = Files.writeString(data.resolve("chest.json"), """
                {
                  "pools": [
                    {"rolls": 1}
                  ]
                }""");
        presenter.attach(tabs);
        presenter.openFile(json);

        editor().listener.onCaretMoved(3, 8);

        assertThat(editor().breadcrumbs).extracting(Breadcrumb::label)
                .containsExactly("pools[0]", "rolls");

        editor().listener.onCaretMoved(1, 1);

        assertThat(editor().breadcrumbs).isEmpty();
    }

    @Test
    void renamingAnOpenFileCanChangeItsLanguage(@TempDir Path dir) throws IOException {
        Path file = Files.writeString(dir.resolve("notes.txt"), "not a command");
        presenter.attach(tabs);
        presenter.openFile(file);
        assertThat(editor().diagnostics).isEmpty();

        presenter.fileMoved(file, dir.resolve("notes.mcfunction"));

        assertThat(editor().title).isEqualTo("notes.mcfunction");
        assertThat(editor().languageSupport).isSameAs(fallback.functions());
        assertThat(editor().diagnostics).singleElement()
                .satisfies(d -> assertThat(d.message()).contains("Unknown command"));
    }

    @Test
    void replaceTextEditsTheActiveTab(@TempDir Path dir) throws IOException {
        Path a = Files.writeString(dir.resolve("a.json"), "{\"a\": 1}");
        Path b = Files.writeString(dir.resolve("b.json"), "{\"b\": 1}");
        presenter.attach(tabs);
        presenter.openFile(a);
        presenter.openFile(b);

        presenter.replaceText("{\"b\": 2}");

        assertThat(editor().text).isEqualTo("{\"b\": 2}");
        assertThat(tabs.tab("a.json").text).isEqualTo("{\"a\": 1}");
    }

    @Test
    void replaceTextOfAFileEditsAndSavesItsTabEvenWhenNotActive(@TempDir Path dir) throws IOException {
        Path a = Files.writeString(dir.resolve("a.json"), "{\"a\": 1}");
        Path b = Files.writeString(dir.resolve("b.json"), "{\"b\": 1}");
        presenter.attach(tabs);
        presenter.openFile(a);
        presenter.openFile(b);

        assertThat(presenter.replaceText(a, "{\"a\": 2}")).isTrue();
        assertThat(presenter.replaceText(dir.resolve("c.json"), "{}")).isFalse();

        assertThat(tabs.tab("a.json").text).isEqualTo("{\"a\": 2}");
        assertThat(presenter.text(a)).contains("{\"a\": 2}");
        assertThat(Files.readString(a)).isEqualTo("{\"a\": 2}");
        assertThat(presenter.currentFile()).contains(b);
        assertThat(presenter.text(dir.resolve("c.json"))).isEmpty();
    }

    @Test
    void resourcePackFilesReachTheLanguageAndSurviveDataPackChanges(@TempDir Path dir) throws IOException {
        Path items = Files.createDirectories(dir.resolve("resourcepack/assets/demo/items"));
        String text = "{\"model\": {\"type\": \"minecraft:model\", \"model\": \"demo:item/wand\"}}";
        Path json = Files.writeString(items.resolve("wand.json"), text);
        presenter.attach(tabs);
        presenter.openFile(json);

        presenter.setResourcePackFiles(List.of("demo/models/item/wand.json"));
        presenter.setDataPackFiles(List.of("demo/function/tick.mcfunction"));

        assertThat(editor().languageSupport.linkAt(text, text.indexOf("item/wand")))
                .map(DocumentLink::path).contains("demo/models/item/wand.json");
    }

    private EditorPresenter withImages(Path dir) {
        FakeWorkspace workspace = new FakeWorkspace(dir);
        EditorPresenter images = editor(ReadOnlyFiles.NONE, List.of(
                new ImageTabKind(PixelEditorPresenter.Factory.of(
                        new PixelArtFiles(new ImageIoPngCodec(), dir.resolve("fallback"))), StatusSink.NONE, workspace,
                        events),
                new StructureTabKind(StructurePresenter.Factory.of(new ImageIoPngCodec(), Runnable::run, Runnable::run),
                        StatusSink.NONE, workspace, Runnable::run)), workspace::root);
        images.attach(tabs);
        return images;
    }

    private static Path png(Path file, int color) throws IOException {
        Pixels pixels = new Pixels(2, 2);
        pixels.fill(color);
        Files.createDirectories(file.getParent());
        return Files.write(file, new ImageIoPngCodec().encode(pixels));
    }

    @Test
    void nbtOpensInAStructurePreviewWithoutText(@TempDir Path dir) throws IOException {
        EditorPresenter structures = withImages(dir);
        Path house = Files.write(dir.resolve("house.nbt"), new byte[]{1, 2, 3});
        structures.openFile(house);

        assertThat(tabs.titles()).containsExactly("house.nbt");
        StructurePresenterTest.FakeStructureView preview = (StructurePresenterTest.FakeStructureView) tabs.selected;
        assertThat(preview.error).startsWith("Cannot show house.nbt");
        assertThat(structures.text()).isEmpty();
        assertThat(structures.save()).contains(house);
        assertThat(Files.readAllBytes(house)).containsExactly(1, 2, 3);
    }

    @Test
    void pngOpensInAPixelEditorTabWithoutText(@TempDir Path dir) throws IOException {
        EditorPresenter images = withImages(dir);
        Path ruby = png(dir.resolve("textures/item/ruby.png"), 0xFFFF0000);
        images.openFile(ruby);

        assertThat(tabs.titles()).containsExactly("ruby.png");
        PixelEditorPresenterTest.FakePixelView image = tabs.image("ruby.png");
        assertThat(tabs.selected).isSameAs(image);
        assertThat(image.image.get(0, 0)).isEqualTo(0xFFFF0000);
        assertThat(images.text()).isEmpty();
        assertThat(images.text(ruby)).isEmpty();
        assertThat(images.currentFile()).contains(ruby);
        assertThat(images.openFiles()).containsExactly(ruby);
    }

    @Test
    void leavingAModifiedImageSavesIt(@TempDir Path dir) throws IOException {
        EditorPresenter images = withImages(dir);
        Path ruby = png(dir.resolve("ruby.png"), 0xFFFF0000);
        Path tick = Files.writeString(dir.resolve("tick.mcfunction"), "say hi");
        images.openFile(ruby);
        PixelEditorPresenterTest.FakePixelView image = tabs.image("ruby.png");
        image.listener.onColorEdited(0xFF0000FF, true);
        image.click(0, 0);

        images.openFile(tick);
        assertThat(new ImageIoPngCodec().decode(Files.readAllBytes(ruby)).get(0, 0)).isEqualTo(0xFF0000FF);
        assertThat(dir.resolve(".intellip/pixelart/ruby.png.json")).isRegularFile();
    }

    @Test
    void renamedImageKeepsItsTabAndSidecar(@TempDir Path dir) throws IOException {
        EditorPresenter images = withImages(dir);
        Path ruby = png(dir.resolve("ruby.png"), 0xFFFF0000);
        images.openFile(ruby);
        tabs.image("ruby.png").listener.onLayerAdded();
        images.save();

        Path gem = dir.resolve("gem.png");
        Files.move(ruby, gem);
        assertThat(images.fileMoved(ruby, gem)).isTrue();
        assertThat(tabs.titles()).containsExactly("gem.png");
        assertThat(dir.resolve(".intellip/pixelart/gem.png.json")).isRegularFile();

        images.onCloseAllRequested();
        images.openFile(gem);
        assertThat(tabs.image("gem.png").layers).hasSize(2);
    }

    @Test
    void unreadableImageOpensNoTab(@TempDir Path dir) throws IOException {
        EditorPresenter images = withImages(dir);
        Path broken = Files.writeString(dir.resolve("broken.png"), "not a png");
        assertThatThrownBy(() -> images.openFile(broken)).isInstanceOf(IOException.class);
        assertThat(tabs.titles()).containsExactly("example.mcfunction");
    }

    @Test
    void oggOpensInASoundPlayerThatStopsWhenItsTabCloses(@TempDir Path dir) throws IOException {
        SoundPresenterTest.FakeOutput output = new SoundPresenterTest.FakeOutput();
        EditorPresenter sounds = editor(ReadOnlyFiles.NONE,
                List.of(new SoundTabKind(SoundPresenter.Factory.of(output, Runnable::run, Runnable::run),
                        StatusSink.NONE)), Optional::empty);
        sounds.attach(tabs);
        Path beep = SoundPresenterTest.copy("beep.ogg", dir.resolve("sounds/beep.ogg"));
        byte[] bytes = Files.readAllBytes(beep);
        sounds.openFile(beep);

        assertThat(tabs.titles()).containsExactly("beep.ogg");
        SoundPresenterTest.FakeSoundView player = (SoundPresenterTest.FakeSoundView) tabs.selected;
        assertThat(player.details.channels()).isEqualTo(1);
        assertThat(sounds.text()).isEmpty();
        assertThat(sounds.text(beep)).isEmpty();

        player.listener.onPlayPause();
        assertThat(output.last().playing).isTrue();
        assertThat(sounds.save()).contains(beep);
        assertThat(Files.readAllBytes(beep)).isEqualTo(bytes);

        sounds.onCloseAllRequested();
        assertThat(output.last().closed).isTrue();
        assertThat(Files.readAllBytes(beep)).isEqualTo(bytes);
    }
}
