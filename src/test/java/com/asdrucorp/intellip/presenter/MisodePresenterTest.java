package com.asdrucorp.intellip.presenter;

import com.asdrucorp.intellip.minecraft.MinecraftDataChangedEvent;
import com.asdrucorp.intellip.language.FallbackGrammar;
import com.asdrucorp.intellip.misode.MisodeGenerators;
import com.asdrucorp.intellip.misode.PackMirror;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

import static org.assertj.core.api.Assertions.assertThat;

class MisodePresenterTest {

    static final String CONFIG = """
            {"versions": [{"id": "26.2"}, {"id": "26.3"}],
             "generators": [{"id": "loot_table", "url": "loot-table"}, {"id": "recipe", "url": "recipe"}]}
            """;
    static final Path LOOT = Path.of("pack", "data", "ns", "loot_table", "chest.json");
    static final Path LOOT_2 = Path.of("pack", "data", "ns", "loot_table", "barrel.json");
    static final Path RECIPE = Path.of("pack", "data", "ns", "recipe", "a.json");
    static final Path FUNCTION = Path.of("pack", "data", "ns", "function", "tick.mcfunction");

    static final class FakeView implements MisodeView {
        Listener listener;
        boolean switchVisible;
        EditorMode mode;
        String progress;
        int percent;
        boolean progressShown;
        String message;
        String notice;
        final List<String> loaded = new ArrayList<>();
        final List<String> sent = new ArrayList<>();
        final List<String> mirrorRoots = new ArrayList<>();
        final List<SentMirror> mirrors = new ArrayList<>();

        @Override
        public void setListener(Listener listener) {
            this.listener = listener;
        }

        @Override
        public void setModeSwitch(boolean visible, String description) {
            switchVisible = visible;
        }

        @Override
        public void showMode(EditorMode mode) {
            this.mode = mode;
        }

        @Override
        public void showProgress(String message, int percent) {
            this.progress = message;
            this.percent = percent;
            this.progressShown = true;
        }

        @Override
        public void hideProgress() {
            progressShown = false;
        }

        @Override
        public void showMessage(String message) {
            this.message = message;
        }

        @Override
        public void setNotice(String notice) {
            this.notice = notice;
        }

        @Override
        public void loadPage(String url) {
            loaded.add(url);
        }

        @Override
        public void sendText(String text) {
            sent.add(text);
        }

        @Override
        public void setMirrorRoot(String rootUri) {
            mirrorRoots.add(rootUri);
        }

        @Override
        public void sendMirror(PackMirror.Batch batch, PackMirror.Project project, boolean last, boolean reload) {
            mirrors.add(new SentMirror(batch, project, last, reload));
        }

        @Override
        public void applyTheme(Theme theme) {
        }
    }

    record SentMirror(PackMirror.Batch batch, PackMirror.Project project, boolean last, boolean reload) {
    }

    record PlanCall(Path root, Map<String, String> mirrored, String version, CompletableFuture<PackMirror.Plan> result) {
    }

    /** Records each plan request; tests complete them. */
    static final class FakePlanner implements PackMirror.Planner {
        final List<PlanCall> calls = new ArrayList<>();

        @Override
        public CompletableFuture<PackMirror.Plan> plan(Path root, Map<String, String> mirrored, String version) {
            PlanCall call = new PlanCall(root, mirrored, version, new CompletableFuture<>());
            calls.add(call);
            return call.result();
        }

        PlanCall last() {
            return calls.getLast();
        }
    }

    static final Path PROJECT = Path.of("project");
    static final PackMirror.Project MISODE_PROJECT =
            new PackMirror.Project("project", PackMirror.rootUri(PROJECT), "ns", null);

    static PackMirror.Plan plan(boolean structural, String... paths) {
        List<PackMirror.Write> writes = Arrays.stream(paths)
                .map(path -> new PackMirror.Write(path, "1:1", "{}")).toList();
        List<PackMirror.Batch> batches = writes.isEmpty() ? List.of() : List.of(new PackMirror.Batch(writes, List.of()));
        Map<String, String> stamps = new HashMap<>();
        for (String path : paths) {
            stamps.put(path, "1:1");
        }
        return new PackMirror.Plan(MISODE_PROJECT, batches, structural, stamps);
    }

    static final class FakeDocument implements ActiveDocument {
        String text = "";
        int replacements;

        @Override
        public String text() {
            return text;
        }

        @Override
        public void replaceText(String text) {
            this.text = text;
            replacements++;
        }
    }

    static final class FakeRuntime implements BrowserRuntime {
        final CompletableFuture<Void> future = new CompletableFuture<>();
        Progress progress;
        int starts;

        @Override
        public CompletableFuture<Void> start(Progress progress) {
            this.progress = progress;
            starts++;
            return future;
        }
    }

    private final FakeView view = new FakeView();
    private final FakeDocument document = new FakeDocument();
    private final FakeRuntime runtime = new FakeRuntime();
    private final FakePlanner planner = new FakePlanner();
    private final List<String> status = new ArrayList<>();
    private MisodePresenter presenter;

    @BeforeEach
    void setUp() {
        MisodeGenerators generators = MisodeGenerators.fromConfig(JsonParser.parseString(CONFIG).getAsJsonObject());
        presenter = new MisodePresenter(() -> CompletableFuture.completedFuture(generators), runtime, planner,
                Runnable::run, (message, busy) -> status.add(message), Runnable::run, "https://misode.example/", true);
        presenter.attach(view, document);
    }

    private void open(Path file, String text) {
        document.text = text;
        presenter.documentOpened(file, text);
    }

    private void edit(String text) {
        document.text = text;
        presenter.textChanged(text);
    }

    /** Opens a loot table in Split mode with the engine started and the page loaded and ready. */
    private void readySplit(String fileText, String pageText) {
        open(LOOT, fileText);
        presenter.onModeSelected(EditorMode.SPLIT);
        runtime.future.complete(null);
        view.listener.onPageReady(pageText);
    }

    @Test
    void offersTheSwitchOnlyForFilesWithAGenerator() {
        open(FUNCTION, "say hi");
        assertThat(view.switchVisible).isFalse();
        open(LOOT, "{}");
        assertThat(view.switchVisible).isTrue();
        assertThat(view.mode).isEqualTo(EditorMode.TEXT);
        assertThat(runtime.starts).isZero();
    }

    @Test
    void filesClaimedByAnotherEditorGetNoGenerator() {
        presenter.setClaimedFiles(LOOT::equals);
        open(LOOT, "{}");
        assertThat(view.switchVisible).isFalse();
        open(RECIPE, "{}");
        assertThat(view.switchVisible).isTrue();
    }

    @Test
    void firstUseShowsInstallProgressThenLoadsTheGenerator() {
        open(LOOT, "{\"pools\": []}");
        presenter.onModeSelected(EditorMode.SPLIT);
        assertThat(runtime.starts).isEqualTo(1);
        assertThat(view.progressShown).isTrue();

        runtime.progress.update(BrowserRuntime.Stage.DOWNLOADING, 41.6f);
        assertThat(view.progress).contains("Downloading");
        assertThat(view.percent).isEqualTo(42);
        assertThat(status).last().asString().contains("42%");
        runtime.progress.update(BrowserRuntime.Stage.EXTRACTING, -1);
        assertThat(view.percent).isEqualTo(-1);
        assertThat(view.loaded).isEmpty();

        runtime.future.complete(null);
        assertThat(view.loaded).containsExactly("https://misode.example/loot-table/");
        assertThat(view.progress).isEqualTo("Loading misode…");
    }

    @Test
    void anEngineThatCannotRunShowsWhy() {
        open(LOOT, "{}");
        presenter.onModeSelected(EditorMode.VIEW);
        runtime.future.completeExceptionally(new IllegalStateException("unsupported platform"));
        assertThat(view.message).contains("unsupported platform");
        assertThat(view.loaded).isEmpty();
    }

    @Test
    void readyPageReceivesTheEditorsText() {
        readySplit("{\"pools\": []}", "{\"type\": \"minecraft:chest\"}");
        assertThat(view.progressShown).isFalse();
        assertThat(view.sent).containsExactly("{\"pools\": []}");
    }

    @Test
    void misodeEditsReachTheEditorAndEchoesDoNot() {
        readySplit("{\"pools\": []}", "{}");
        // misode reformats what it was sent: same meaning, nothing to do.
        view.listener.onPageTextChanged("""
                {
                  "pools": []
                }
                """);
        assertThat(document.replacements).isZero();

        view.listener.onPageTextChanged("""
                {
                  "pools": [{"rolls": 1}]
                }
                """);
        assertThat(document.text).isEqualTo("""
                {
                  "pools": [{"rolls": 1}]
                }
                """);
        // The editor reporting that change back does not bounce it to misode again.
        edit(document.text);
        assertThat(view.sent).hasSize(1);
    }

    @Test
    void editorEditsReachMisodeOnlyWhileValid() {
        readySplit("{}", "{}");
        assertThat(view.sent).isEmpty();
        edit("{\"pools\": [");
        assertThat(view.sent).isEmpty();
        assertThat(view.notice).contains("errors");
        edit("{\"pools\": []}");
        assertThat(view.sent).containsExactly("{\"pools\": []}");
        assertThat(view.notice).isNull();
    }

    @Test
    void misodesStaleStateNeverOverwritesTheFile() {
        // The editor's JSON is broken, misode shows its own last draft: the draft is not copied into the file.
        readySplit("{\"pools\": [", "{\"type\": \"minecraft:entity\"}");
        assertThat(document.replacements).isZero();
        assertThat(view.sent).isEmpty();
    }

    @Test
    void blankFilesStartAsAnEmptyObjectWithoutTouchingTheFile() {
        readySplit("", "{\"type\": \"minecraft:entity\"}");
        assertThat(view.sent).containsExactly("{}");
        view.listener.onPageTextChanged("{}\n");
        assertThat(document.text).isEmpty();
    }

    @Test
    void textModeStopsSyncing() {
        readySplit("{}", "{}");
        presenter.onModeSelected(EditorMode.TEXT);
        edit("{\"a\": 1}");
        assertThat(view.sent).isEmpty();
        presenter.onModeSelected(EditorMode.SPLIT);
        assertThat(view.sent).containsExactly("{\"a\": 1}");
        assertThat(view.loaded).hasSize(1);
    }

    @Test
    void anotherFileOfTheSameKindReusesThePage() {
        readySplit("{}", "{}");
        open(LOOT_2, "{\"pools\": []}");
        assertThat(view.loaded).hasSize(1);
        assertThat(view.sent).containsExactly("{\"pools\": []}");
    }

    @Test
    void anotherKindLoadsItsGenerator() {
        readySplit("{}", "{}");
        open(RECIPE, "{\"type\": \"minecraft:crafting_shaped\"}");
        assertThat(view.loaded).containsExactly("https://misode.example/loot-table/", "https://misode.example/recipe/");
        // Nothing is synced until the new page is ready.
        view.listener.onPageTextChanged("{\"type\": \"other\"}");
        assertThat(document.replacements).isZero();
    }

    @Test
    void filesWithoutAGeneratorFallBackToTextAndKeepThePreference() {
        readySplit("{}", "{}");
        open(FUNCTION, "say hi");
        assertThat(view.mode).isEqualTo(EditorMode.TEXT);
        open(LOOT, "{}");
        assertThat(view.mode).isEqualTo(EditorMode.SPLIT);
    }

    @Test
    void leavingTheGeneratorInsideMisodeStopsSyncing() {
        readySplit("{}", "{}");
        view.listener.onPageLeft();
        view.listener.onPageTextChanged("{\"other\": true}");
        assertThat(document.replacements).isZero();
        assertThat(view.notice).contains("Not synced");
        presenter.onModeSelected(EditorMode.SPLIT);
        assertThat(view.loaded).hasSize(2);
    }

    @Test
    void usesTheActiveMinecraftVersionWhenMisodeKnowsIt() {
        presenter.onMinecraftDataChanged(new MinecraftDataChangedEvent(FallbackGrammar.languages(), "26.3"));
        readySplit("{}", "{}");
        assertThat(view.loaded).containsExactly("https://misode.example/loot-table/?version=26.3");
    }

    @Test
    void withoutAProjectThePageIsReleasedAtOnce() {
        open(LOOT, "{}");
        presenter.onModeSelected(EditorMode.SPLIT);
        runtime.future.complete(null);
        assertThat(view.mirrorRoots).containsExactly((String) null);

        view.listener.onMirrorState(Map.of());
        assertThat(planner.calls).isEmpty();
        assertThat(view.mirrors).singleElement().satisfies(sent -> {
            assertThat(sent.last()).isTrue();
            assertThat(sent.reload()).isFalse();
            assertThat(sent.project()).isNull();
        });
    }

    @Test
    void withMirroringOffTheProjectIsNeverCopied() {
        MisodeGenerators generators = MisodeGenerators.fromConfig(JsonParser.parseString(CONFIG).getAsJsonObject());
        presenter = new MisodePresenter(() -> CompletableFuture.completedFuture(generators), runtime, planner,
                Runnable::run, (message, busy) -> status.add(message), Runnable::run, "https://misode.example/", true,
                false);
        presenter.attach(view, document);
        presenter.setProject(PROJECT);
        open(LOOT, "{}");
        presenter.onModeSelected(EditorMode.SPLIT);
        runtime.future.complete(null);

        assertThat(view.mirrorRoots).containsExactly((String) null);
        view.listener.onMirrorState(Map.of());
        assertThat(planner.calls).isEmpty();
    }

    @Test
    void eachPageLoadMirrorsTheProjectBeforeItIsReady() {
        presenter.setProject(PROJECT);
        open(LOOT, "{}");
        presenter.onModeSelected(EditorMode.SPLIT);
        runtime.future.complete(null);
        assertThat(view.mirrorRoots).containsExactly(PackMirror.rootUri(PROJECT));

        view.listener.onMirrorState(Map.of("old.json", "1:1"));
        assertThat(planner.last().root()).isEqualTo(PROJECT);
        assertThat(planner.last().mirrored()).containsEntry("old.json", "1:1");

        planner.last().result().complete(plan(true, "datapack/data/ns/loot_table/chest.json"));
        assertThat(view.mirrors).singleElement().satisfies(sent -> {
            assertThat(sent.batch().writes()).extracting(PackMirror.Write::path)
                    .containsExactly("datapack/data/ns/loot_table/chest.json");
            assertThat(sent.project()).isEqualTo(MISODE_PROJECT);
            assertThat(sent.last()).isTrue();
            // During the page's start the page reloads itself; nothing else changes here.
            assertThat(sent.reload()).isTrue();
        });
        assertThat(view.loaded).hasSize(1);
    }

    @Test
    void anUpToDateMirrorStillReleasesThePage() {
        presenter.setProject(PROJECT);
        open(LOOT, "{}");
        presenter.onModeSelected(EditorMode.SPLIT);
        runtime.future.complete(null);
        view.listener.onMirrorState(Map.of());
        planner.last().result().complete(plan(false));
        assertThat(view.mirrors).singleElement().satisfies(sent -> {
            assertThat(sent.batch().writes()).isEmpty();
            assertThat(sent.last()).isTrue();
            assertThat(sent.reload()).isFalse();
        });
    }

    /** A project mirrored and its loot table page ready. */
    private void readyMirrored() {
        presenter.setProject(PROJECT);
        open(LOOT, "{}");
        presenter.onModeSelected(EditorMode.SPLIT);
        runtime.future.complete(null);
        view.listener.onMirrorState(Map.of());
        planner.last().result().complete(plan(false, "a.json"));
        view.listener.onPageReady("{}");
        view.mirrors.clear();
    }

    @Test
    void switchingFilesSendsChangedContentsWithoutAReload() {
        readyMirrored();
        open(LOOT_2, "{\"pools\": []}");
        assertThat(planner.last().mirrored()).containsEntry("a.json", "1:1");

        planner.last().result().complete(plan(false, "a.json"));
        assertThat(view.mirrors).singleElement().satisfies(sent -> assertThat(sent.reload()).isFalse());
        assertThat(view.progressShown).isFalse();
        view.listener.onPageTextChanged("{\"pools\": [{}]}");
        assertThat(document.text).isEqualTo("{\"pools\": [{}]}");
    }

    @Test
    void switchingFilesAfterFilesWereAddedReloadsThePage() {
        readyMirrored();
        open(LOOT_2, "{\"pools\": []}");
        planner.last().result().complete(plan(true, "a.json", "new.json"));

        assertThat(view.mirrors).singleElement().satisfies(sent -> assertThat(sent.reload()).isTrue());
        assertThat(view.progressShown).isTrue();
        // The page is reloading: what it shows now is not synced.
        view.listener.onPageTextChanged("{\"type\": \"other\"}");
        assertThat(document.replacements).isZero();

        // After the reload the page reports its state again, then becomes ready.
        view.listener.onMirrorState(Map.of("a.json", "1:1", "new.json", "1:1"));
        assertThat(planner.last().mirrored()).containsKey("new.json");
    }

    @Test
    void aPlanForAnEarlierPageIsDropped() {
        presenter.setProject(PROJECT);
        open(LOOT, "{}");
        presenter.onModeSelected(EditorMode.SPLIT);
        runtime.future.complete(null);
        view.listener.onMirrorState(Map.of());
        PlanCall stale = planner.last();

        open(RECIPE, "{}");
        stale.result().complete(plan(true, "a.json"));
        assertThat(view.mirrors).isEmpty();
    }

    @Test
    void openingAnotherProjectReloadsThePageForIt() {
        readyMirrored();
        Path other = Path.of("other");
        presenter.setProject(other);
        assertThat(view.loaded).hasSize(2);
        assertThat(view.mirrorRoots).last().isEqualTo(PackMirror.rootUri(other));
    }

    @Test
    void loadFailuresAreShownAndRetried() {
        readySplit("{}", "{}");
        view.listener.onPageFailed("ERR_INTERNET_DISCONNECTED");
        assertThat(view.message).contains("ERR_INTERNET_DISCONNECTED");
        presenter.onModeSelected(EditorMode.SPLIT);
        assertThat(view.loaded).hasSize(2);
    }
}
