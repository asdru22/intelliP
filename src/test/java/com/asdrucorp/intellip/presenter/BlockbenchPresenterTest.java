package com.asdrucorp.intellip.presenter;

import com.asdrucorp.intellip.blockbench.ModelTextures;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

import static org.assertj.core.api.Assertions.assertThat;

class BlockbenchPresenterTest {

    static final Path MODEL = Path.of("rp", "assets", "brt", "models", "item", "minigun.json");
    static final Path MODEL_2 = Path.of("rp", "assets", "brt", "models", "item", "barrel.json");
    static final Path TEXTURE = Path.of("rp", "assets", "brt", "textures", "item", "minigun.png");
    static final Path LOOT = Path.of("dp", "data", "brt", "loot_table", "chest.json");
    static final String MINIGUN = "{\"textures\": {\"0\": \"brt:item/minigun\"}, \"elements\": []}";

    record Loaded(String name, String text, Map<String, String> textures) {
    }

    record Saved(Path model, String location, byte[] png) {
    }

    static final class FakeView implements BlockbenchView {
        boolean switchVisible;
        Mode mode;
        boolean progressShown;
        String message;
        String notice;
        final List<String> pages = new ArrayList<>();
        final List<Loaded> loaded = new ArrayList<>();

        @Override
        public void setListener(Listener listener) {
        }

        @Override
        public void setModeSwitch(boolean visible, String description) {
            switchVisible = visible;
        }

        @Override
        public void showMode(Mode mode) {
            this.mode = mode;
        }

        @Override
        public void showProgress(String message, int percent) {
            progressShown = true;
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
            pages.add(url);
        }

        @Override
        public void loadModel(String name, String text, Map<String, String> textures) {
            loaded.add(new Loaded(name, text, textures));
        }

        @Override
        public void applyTheme(Theme theme) {
        }
    }

    final FakeView view = new FakeView();
    final List<Saved> saved = new ArrayList<>();
    final List<String> statuses = new ArrayList<>();
    final List<String> replaced = new ArrayList<>();
    final CompletableFuture<Void> engine = new CompletableFuture<>();
    String text = MINIGUN;
    int saves;
    BlockbenchPresenter presenter;

    @BeforeEach
    void setUp() {
        ModelTextures.Store store = new ModelTextures.Store() {
            @Override
            public CompletableFuture<Map<String, String>> load(Path model, String modelText, List<Path> packs) {
                return CompletableFuture.completedFuture(Map.of("brt:item/minigun", "data:image/png;base64,AA=="));
            }

            @Override
            public CompletableFuture<Path> save(Path model, String location, byte[] png, List<Path> packs) {
                saved.add(new Saved(model, location, png));
                return CompletableFuture.completedFuture(TEXTURE);
            }
        };
        presenter = new BlockbenchPresenter(progress -> engine, store, Runnable::run, Runnable::run,
                "https://web.blockbench.net", true);
        presenter.attach(view, new BlockbenchPresenter.Document() {
            @Override
            public String text() {
                return text;
            }

            @Override
            public void replaceText(String newText) {
                replaced.add(newText);
                text = newText;
                presenter.textChanged(newText);
            }
        }, new BlockbenchPresenter.Host() {
            @Override
            public List<Path> resourcePacks() {
                return List.of(Path.of("rp"));
            }

            @Override
            public void save() {
                saves++;
            }

            @Override
            public void showStatus(String message, boolean busy) {
                statuses.add(message);
            }
        });
    }

    /** Opens the model in Split mode with the page up and the model loaded. */
    private void openInSplit() {
        presenter.documentOpened(MODEL, text);
        presenter.onModeSelected(BlockbenchView.Mode.SPLIT);
        engine.complete(null);
        presenter.onPageReady();
        presenter.onModelLoaded("{\"credit\": \"Made with Blockbench\", \"textures\": {\"0\": \"brt:item/minigun\"}}");
    }

    @Test
    void onlyModelsGetTheSwitch() {
        presenter.documentOpened(LOOT, "{}");
        assertThat(view.switchVisible).isFalse();
        presenter.documentOpened(TEXTURE, "");
        assertThat(view.switchVisible).isFalse();
        presenter.documentOpened(MODEL, text);
        assertThat(view.switchVisible).isTrue();
        assertThat(presenter.claims(MODEL)).isTrue();
        assertThat(presenter.claims(LOOT)).isFalse();
    }

    @Test
    void textModeStartsNothing() {
        presenter.documentOpened(MODEL, text);
        assertThat(view.mode).isEqualTo(BlockbenchView.Mode.TEXT);
        assertThat(view.pages).isEmpty();
        assertThat(view.progressShown).isFalse();
    }

    @Test
    void splitStartsTheEngineThenLoadsTheModelWithItsTextures() {
        presenter.documentOpened(MODEL, text);
        presenter.onModeSelected(BlockbenchView.Mode.SPLIT);
        assertThat(view.progressShown).isTrue();
        assertThat(view.pages).isEmpty();

        engine.complete(null);
        assertThat(view.pages).containsExactly("https://web.blockbench.net");
        presenter.onPageReady();

        assertThat(view.loaded).containsExactly(
                new Loaded("minigun.json", MINIGUN, Map.of("brt:item/minigun", "data:image/png;base64,AA==")));
        assertThat(view.progressShown).isFalse();
    }

    @Test
    void theLoadedModelIsABaselineThatNeverReachesTheFile() {
        openInSplit();
        presenter.onModelChanged("{\"credit\": \"Made with Blockbench\", \"textures\": {\"0\": \"brt:item/minigun\"}}");
        assertThat(replaced).isEmpty();
    }

    @Test
    void blockbenchEditsReachTheEditorWithoutReloading() {
        openInSplit();
        String edited = "{\"textures\": {\"0\": \"brt:item/minigun\"}, \"elements\": [{\"from\": [0, 0, 0]}]}";
        presenter.onModelChanged(edited);

        assertThat(replaced).containsExactly(edited);
        // The editor's echo of Blockbench's edit does not reload the model.
        assertThat(view.loaded).hasSize(1);
    }

    @Test
    void editorEditsReloadTheModel() {
        openInSplit();
        text = "{\"textures\": {\"0\": \"brt:item/minigun\"}, \"elements\": [{\"from\": [1, 1, 1]}]}";
        presenter.textChanged(text);
        assertThat(view.loaded).hasSize(2);
        assertThat(view.loaded.get(1).text()).isEqualTo(text);

        // Reformatting the same model reloads nothing.
        text = text.replace(" ", "");
        presenter.textChanged(text);
        assertThat(view.loaded).hasSize(2);
    }

    @Test
    void invalidJsonKeepsTheLastModel() {
        openInSplit();
        text = "{\"textures\": ";
        presenter.textChanged(text);
        assertThat(view.loaded).hasSize(1);
        assertThat(view.notice).contains("errors");
    }

    @Test
    void switchingModelsLoadsTheOtherModel() {
        openInSplit();
        text = "{\"elements\": []}";
        presenter.documentOpened(MODEL_2, text);
        assertThat(view.loaded).hasSize(2);
        assertThat(view.loaded.get(1).name()).isEqualTo("barrel.json");
        assertThat(view.pages).hasSize(1);

        presenter.documentOpened(LOOT, "{}");
        assertThat(view.switchVisible).isFalse();
        assertThat(view.mode).isEqualTo(BlockbenchView.Mode.TEXT);
    }

    @Test
    void changesFromAnEarlierModelAreIgnoredWhileTheNextLoads() {
        openInSplit();
        presenter.documentOpened(MODEL_2, "{\"elements\": []}");
        // Blockbench has not confirmed the new load: a late change of the old model must not touch the new file.
        presenter.onModelChanged("{\"elements\": [{\"from\": [2, 2, 2]}]}");
        assertThat(replaced).isEmpty();
    }

    @Test
    void paintedTexturesAreSaved() {
        openInSplit();
        presenter.onTextureChanged("brt:item/minigun", new byte[]{1, 2, 3});

        assertThat(saved).hasSize(1);
        assertThat(saved.getFirst().model()).isEqualTo(MODEL);
        assertThat(saved.getFirst().location()).isEqualTo("brt:item/minigun");
        assertThat(statuses).contains("Saved texture minigun.png");
    }

    @Test
    void saveInBlockbenchSavesTheFile() {
        openInSplit();
        presenter.onSaveRequested();
        assertThat(saves).isEqualTo(1);
    }

    @Test
    void engineFailureIsShown() {
        presenter.documentOpened(MODEL, text);
        presenter.onModeSelected(BlockbenchView.Mode.BLOCKBENCH);
        engine.completeExceptionally(new IllegalStateException("no GPU"));
        assertThat(view.message).contains("no GPU");
    }

    @Test
    void disabledOffersNothing() {
        BlockbenchPresenter off = new BlockbenchPresenter(progress -> engine, null, Runnable::run, Runnable::run, "", false);
        FakeView other = new FakeView();
        off.attach(other, null, null);
        off.documentOpened(MODEL, text);
        assertThat(other.switchVisible).isFalse();
        assertThat(off.claims(MODEL)).isFalse();
    }
}
