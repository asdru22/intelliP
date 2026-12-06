package com.asdrucorp.intellip.presenter;

import com.asdrucorp.intellip.language.CompletionResult;
import com.asdrucorp.intellip.language.Diagnostic;
import com.asdrucorp.intellip.language.LanguageSupport;
import com.asdrucorp.intellip.language.SemanticToken;
import com.asdrucorp.intellip.pixelart.Pixels;
import com.asdrucorp.intellip.pixelart.PngCodec;
import com.asdrucorp.intellip.project.ItemBoilerplate;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

class NewItemPresenterTest {

    static final class FakeView implements NewItemView {
        Listener listener;
        Form form;
        List<String> items = List.of();
        List<String> files = List.of();
        String problem;
        boolean createEnabled;
        boolean opened;
        boolean closed;

        @Override
        public void setListener(Listener listener) {
            this.listener = listener;
        }

        @Override
        public void setForm(Form form) {
            this.form = form;
        }

        @Override
        public void setBaseItems(List<String> items) {
            this.items = items;
        }

        @Override
        public void setFiles(List<String> files) {
            this.files = files;
        }

        @Override
        public void setValidationMessage(String message) {
            problem = message;
        }

        @Override
        public void setCreateEnabled(boolean enabled) {
            createEnabled = enabled;
        }

        @Override
        public void open() {
            opened = true;
        }

        @Override
        public void close() {
            closed = true;
        }

        void type(String id, String base, String name) {
            Form typed = new Form(id, base, name);
            form = typed;
            listener.onFormChanged(typed);
        }
    }

    @TempDir
    Path root;
    final FakeView view = new FakeView();
    final Map<Path, String> openTabs = new HashMap<>();
    ItemBoilerplate created;
    NewItemPresenter presenter;
    Path data;
    Path assets;

    static final PngCodec PNG = new PngCodec() {
        @Override
        public Pixels decode(byte[] png) {
            throw new UnsupportedOperationException();
        }

        @Override
        public byte[] encode(Pixels pixels) {
            return new byte[] {(byte) pixels.width(), (byte) pixels.height()};
        }
    };

    @BeforeEach
    void setUp() throws IOException {
        data = Files.createDirectories(root.resolve("datapack/data/brt"));
        data = data.getParent();
        assets = Files.createDirectories(root.resolve("resourcepack/assets/brt")).getParent();
        presenter = new NewItemPresenter(PNG);
        presenter.attach(view, new NewItemPresenter.Host() {
            @Override
            public Optional<Path> projectRoot() {
                return Optional.of(root);
            }

            @Override
            public Optional<Path> dataFolder() {
                return Optional.of(data);
            }

            @Override
            public List<Path> resourcePacks() {
                return List.of(root.resolve("resourcepack"));
            }

            @Override
            public LanguageSupport language() {
                return new LanguageSupport() {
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
                        return "test";
                    }

                    @Override
                    public List<String> registryEntries(String registry) {
                        return registry.equals("minecraft:item")
                                ? List.of("minecraft:stick", "minecraft:poisonous_potato") : List.of();
                    }
                };
            }

            @Override
            public Optional<String> text(Path file) {
                return Optional.ofNullable(openTabs.get(file));
            }

            @Override
            public boolean replaceText(Path file, String text) {
                if (!openTabs.containsKey(file)) {
                    return false;
                }
                openTabs.put(file, text);
                return true;
            }

            @Override
            public void created(ItemBoilerplate item, ItemBoilerplate.Files files) {
                created = item;
            }
        });
    }

    @Test
    void startsWithTheProjectNamespaceAndOffersTheGameItems() {
        assertThat(view.opened).isTrue();
        assertThat(view.form.id()).isEqualTo("brt:");
        assertThat(view.form.baseItem()).isEqualTo(NewItemPresenter.DEFAULT_BASE_ITEM);
        assertThat(view.items).contains("minecraft:stick");
        assertThat(view.createEnabled).isFalse();
    }

    @Test
    void nameFollowsTheIdUntilTyped() {
        view.type("brt:ruby_sword", "stick", "");
        assertThat(view.form.translation()).isEqualTo("Ruby Sword");
        view.type("brt:ruby_sword", "stick", "Sword of Rubies");
        view.type("brt:ruby_blade", "stick", "Sword of Rubies");
        assertThat(view.form.translation()).isEqualTo("Sword of Rubies");
    }

    @Test
    void refusesUnknownBaseItems() {
        view.type("brt:ruby_sword", "minecraft:stik", "Ruby Sword");
        assertThat(view.problem).contains("minecraft:stik");
        assertThat(view.createEnabled).isFalse();
    }

    @Test
    void createsEveryFileAndTheTranslation() throws IOException {
        Path lang = assets.resolve("brt/lang/en_us.json");
        Files.createDirectories(lang.getParent());
        Files.writeString(lang, "{\n  \"item.brt.other\": \"Other\"\n}\n");
        view.type("brt:minigun", "poisonous_potato", "");
        assertThat(view.problem).isNull();
        assertThat(view.files).contains("datapack/data/brt/loot_table/items/minigun.json",
                "resourcepack/assets/brt/textures/item/minigun.png");

        view.listener.onCreateRequested();

        assertThat(view.closed).isTrue();
        assertThat(created.id()).isEqualTo("brt:minigun");
        assertThat(Files.readString(data.resolve("brt/loot_table/items/minigun.json")))
                .contains("\"minecraft:poisonous_potato\"", "\"item.brt.minigun\"");
        assertThat(assets.resolve("brt/items/minigun.json")).exists();
        assertThat(assets.resolve("brt/models/item/minigun.json")).exists();
        assertThat(Files.readAllBytes(assets.resolve("brt/textures/item/minigun.png"))).containsExactly(16, 16);
        assertThat(Files.readString(lang)).contains("\"item.brt.other\": \"Other\",\n  \"item.brt.minigun\": \"Minigun\"");
    }

    @Test
    void translationGoesThroughAnOpenTab() {
        Path lang = assets.resolve("brt/lang/en_us.json");
        openTabs.put(lang, "{}");
        view.type("brt:minigun", "poisonous_potato", "Minigun");
        view.listener.onCreateRequested();
        assertThat(openTabs.get(lang)).contains("\"item.brt.minigun\": \"Minigun\"");
        assertThat(lang).doesNotExist();
    }

    @Test
    void refusesExistingFiles() throws IOException {
        Path model = assets.resolve("brt/models/item/minigun.json");
        Files.createDirectories(model.getParent());
        Files.writeString(model, "{}");
        view.type("brt:minigun", "poisonous_potato", "Minigun");
        assertThat(view.problem).contains("already exists");
        assertThat(view.createEnabled).isFalse();
    }
}
