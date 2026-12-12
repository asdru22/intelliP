package com.asdrucorp.intellip.presenter;

import com.asdrucorp.intellip.language.CompletionResult;
import com.asdrucorp.intellip.language.Diagnostic;
import com.asdrucorp.intellip.language.GameData;
import com.asdrucorp.intellip.language.LootTableFormat;
import com.asdrucorp.intellip.language.SemanticToken;
import com.asdrucorp.intellip.pixelart.Pixels;
import com.asdrucorp.intellip.pixelart.PngCodec;
import com.asdrucorp.intellip.project.ItemBoilerplate;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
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

        List<String> modifiers = List.of();

        @Override
        public void setModifiers(List<String> modifiers) {
            this.modifiers = modifiers;
        }

        void type(String id, String base, String name) {
            type(id, base, name, form.modifiers());
        }

        void type(String id, String base, String name, String modifiers) {
            Form typed = new Form(id, base, name, modifiers);
            form = typed;
            listener.onFormChanged(typed);
        }
    }

    @TempDir
    Path root;
    final FakeView view = new FakeView();
    final Map<Path, String> openTabs = new HashMap<>();
    ItemBoilerplate created;
    List<JsonElement> defaults = List.of(new JsonPrimitive("brt:item/lore"));
    boolean referenceFunction;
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
        Files.createDirectories(data.resolve("item_modifier/item"));
        Files.writeString(data.resolve("item_modifier/item/lore.json"), "{}");
        data = data.getParent();
        assets = Files.createDirectories(root.resolve("resourcepack/assets/brt")).getParent();
        FakeWorkspace workspace = new FakeWorkspace(root) {
            @Override
            public List<JsonElement> itemModifiers() {
                return defaults;
            }

            @Override
            public void saveItemModifiers(List<JsonElement> ids) {
                defaults = ids;
            }
        };
        workspace.resourcePacks.add(root.resolve("resourcepack"));
        workspace.game = new GameData() {
            @Override
            public String description() {
                return "test";
            }

            @Override
            public List<String> registryEntries(String registry) {
                if (registry.equals("minecraft:loot_function_type")) {
                    return referenceFunction ? List.of("minecraft:reference") : List.of("minecraft:set_name");
                }
                return registry.equals("minecraft:item")
                        ? List.of("minecraft:stick", "minecraft:poisonous_potato") : List.of();
            }

            @Override
            public Optional<JsonObject> defaultComponents(String item) {
                if (!item.equals("minecraft:stick")) {
                    return Optional.empty();
                }
                JsonObject components = new JsonObject();
                components.addProperty("minecraft:max_stack_size", 64);
                components.addProperty("minecraft:item_model", "minecraft:stick");
                return Optional.of(components);
            }

            @Override
            public LootTableFormat lootTableFormat() {
                // versions that still register minecraft:reference are the ones before 26.x
                return referenceFunction ? LootTableFormat.LEGACY : LootTableFormat.CURRENT;
            }
        };
        presenter = new NewItemPresenter(PNG, workspace);
        presenter.attach(view, new OpenDocuments() {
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
        }, new NewItemPresenter.Host() {
            @Override
            public Optional<Path> dataFolder() {
                return Optional.of(data);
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
    void appliesTheProjectsDefaultModifiersAndRemembersNewOnes() throws IOException {
        assertThat(view.form.modifiers()).isEqualTo("\"brt:item/lore\"");
        assertThat(view.modifiers).contains("brt:item/lore");
        view.type("brt:minigun", "stick", "Minigun", "brt:item/lore");
        assertThat(view.problem).contains("not JSON");
        view.type("brt:minigun", "stick", "Minigun",
                """
                        "brt:item/lore",
                        {"function": "minecraft:reference", "name": "brt:glow"}""");
        view.listener.onCreateRequested();
        assertThat(Files.readString(data.resolve("brt/loot_table/items/minigun.json")))
                .contains("\"brt:item/lore\"", "\"name\": \"brt:glow\"", "\"modifier\": [",
                        "\"type\": \"minecraft:set_name\"")
                .doesNotContain("\"functions\"");
        assertThat(defaults).hasSize(2);
        assertThat(defaults.get(1).getAsJsonObject().get("name").getAsString()).isEqualTo("brt:glow");
    }

    @Test
    void writesTheBaseItemsDefaultComponents() throws IOException {
        view.type("brt:wand", "stick", "Wand", "");
        view.listener.onCreateRequested();
        assertThat(Files.readString(data.resolve("brt/loot_table/items/wand.json")))
                .contains("\"minecraft:max_stack_size\": 64", "\"minecraft:item_model\": \"brt:wand\"")
                .doesNotContain("\"minecraft:stick\"\n", "\"minecraft:item_model\": \"minecraft:stick\"");
    }

    @Test
    void addsAPickedModifierAsTheVersionReadsIt() {
        view.type("brt:minigun", "stick", "Minigun", "");
        view.listener.onModifierChosen("brt:item/lore");
        assertThat(view.form.modifiers()).isEqualTo("\"brt:item/lore\"");
        referenceFunction = true;
        view.listener.onModifierChosen("brt:item/glow");
        assertThat(ItemBoilerplate.parseModifiers(view.form.modifiers()).functions().get(1).getAsJsonObject()
                .get("function").getAsString()).isEqualTo("minecraft:reference");
        assertThat(view.problem).isNull();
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
        Files.writeString(lang, """
                {
                  "item.brt.other": "Other"
                }
                """);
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
