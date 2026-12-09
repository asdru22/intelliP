package com.asdrucorp.intellip.presenter;

import com.asdrucorp.intellip.language.lang.TranslationTable;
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

class TranslationPresenterTest {

    static final class FakeView implements TranslationView {
        Listener listener;
        boolean switchVisible;
        EditorMode mode;
        TranslationTable table;
        String openLanguage;
        String notice;
        boolean answer = true;
        final List<String> questions = new ArrayList<>();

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
        public void showTable(TranslationTable table, String language) {
            this.table = table;
            this.openLanguage = language;
        }

        @Override
        public void setNotice(String notice) {
            this.notice = notice;
        }

        @Override
        public boolean confirm(String title, String message, String confirmLabel) {
            questions.add(message);
            return answer;
        }

        String asked;
        /** What the user types into the dialog; null cancels it. */
        String reply = "Minigun";

        @Override
        public Optional<String> ask(String title, String message, String initial) {
            asked = message + " [" + initial + "]";
            return Optional.ofNullable(reply);
        }

        @Override
        public void applyTheme(Theme theme) {
        }
    }

    /** The project's resource packs, and what the presenter opened or reported. */
    static final class FakeHost {
        final FakeWorkspace workspace = new FakeWorkspace();
        final List<Path> packs = workspace.resourcePacks;
        Path opened;
        int line;
        String status;

        /** The navigator. */
        void openFile(Path file, int line) {
            opened = file;
            this.line = line;
        }

        /** The status bar sink. */
        void showStatus(String message) {
            status = message;
        }
    }

    @TempDir
    Path dir;
    private Path lang;
    private Path english;
    private Path italian;
    private final FakeView view = new FakeView();
    private final FakeDocuments documents = new FakeDocuments();
    private final FakeHost host = new FakeHost();
    private final TranslationPresenter presenter = new TranslationPresenter((message, busy) -> host.showStatus(message),
            host.workspace, (file, line, focus) -> host.openFile(file, line));

    @BeforeEach
    void setUp() throws IOException {
        lang = Files.createDirectories(dir.resolve("resourcepack/assets/demo/lang"));
        english = Files.writeString(lang.resolve("en_us.json"), """
                {
                  "item.wand": "Wand",
                  "item.ore": "Ore"
                }
                """);
        italian = Files.writeString(lang.resolve("it_it.json"), """
                {
                  "item.wand": "Bacchetta"
                }
                """);
        host.packs.add(dir.resolve("resourcepack"));
        presenter.attach(view, documents);
    }

    private void openTable(Path file) throws IOException {
        documents.open.put(file, Files.readString(file));
        presenter.documentOpened(file, documents.open.get(file));
        view.listener.onModeSelected(EditorMode.VIEW);
    }

    @Test
    void offersTheSwitchOnlyForLanguageFiles() throws IOException {
        Path function = Files.createDirectories(dir.resolve("datapack/data/demo/function")).resolve("tick.mcfunction");

        presenter.documentOpened(english, "{}");
        assertThat(view.switchVisible).isTrue();
        assertThat(view.mode).isEqualTo(EditorMode.TEXT);
        assertThat(view.table).isNull();

        presenter.documentOpened(function, "say hi");
        assertThat(view.switchVisible).isFalse();
        assertThat(view.mode).isEqualTo(EditorMode.TEXT);
    }

    @Test
    void tableModeShowsEveryLanguageOfTheFolderAndStaysAcrossFiles() throws IOException {
        openTable(italian);

        assertThat(view.mode).isEqualTo(EditorMode.VIEW);
        assertThat(view.openLanguage).isEqualTo("it_it");
        assertThat(view.table.languages()).containsExactly("en_us", "it_it");
        assertThat(view.table.keys()).containsExactly("item.wand", "item.ore");
        assertThat(view.table.isMissing("item.ore", "it_it")).isTrue();
        assertThat(view.notice).isNull();

        presenter.documentOpened(Path.of("other.mcfunction"), "");
        assertThat(view.mode).isEqualTo(EditorMode.TEXT);
        presenter.documentOpened(english, Files.readString(english));
        assertThat(view.mode).isEqualTo(EditorMode.VIEW);
        assertThat(view.openLanguage).isEqualTo("en_us");
    }

    @Test
    void readsOpenTabsRatherThanTheDisk() throws IOException {
        openTable(english);

        documents.open.put(english, "{\"item.wand\": \"Wand\", \"item.new\": \"New\"}");
        presenter.textChanged(documents.open.get(english));

        assertThat(view.table.keys()).containsExactly("item.wand", "item.new");
    }

    @Test
    void ctrlClickOnAMissingCellAddsTheDefaultValueToTheFileOnDisk() throws IOException {
        openTable(english);

        view.listener.onMissingActivated("item.ore", "it_it");

        assertThat(view.questions).singleElement().satisfies(question -> assertThat(question)
                .contains("it_it has no translation for \"item.ore\"").contains("en_us value \"Ore\""));
        assertThat(Files.readString(italian))
                .isEqualTo("""
                        {
                          "item.wand": "Bacchetta",
                          "item.ore": "Ore"
                        }
                        """);
        assertThat(view.table.isMissing("item.ore", "it_it")).isFalse();
    }

    @Test
    void declinedPromptChangesNothing() throws IOException {
        openTable(english);
        view.answer = false;

        view.listener.onMissingActivated("item.ore", "it_it");

        assertThat(Files.readString(italian)).isEqualTo("""
                {
                  "item.wand": "Bacchetta"
                }
                """);
    }

    @Test
    void editsGoThroughTheOpenTab() throws IOException {
        openTable(italian);

        view.listener.onValueEdited("item.wand", "it_it", "Bacchetta magica");

        assertThat(documents.open.get(italian)).isEqualTo("""
                {
                  "item.wand": "Bacchetta magica"
                }
                """);
        assertThat(Files.readString(italian)).isEqualTo("""
                {
                  "item.wand": "Bacchetta"
                }
                """);
        assertThat(view.table.value("item.wand", "it_it")).isEqualTo("Bacchetta magica");
    }

    @Test
    void anUnchangedValueWritesNothing() throws IOException {
        openTable(english);
        documents.open.remove(english);
        Files.writeString(english, "{\"item.wand\":\"Wand\",   \"item.ore\":\"Ore\"}");

        view.listener.onValueEdited("item.wand", "en_us", "Wand");

        assertThat(Files.readString(english)).isEqualTo("{\"item.wand\":\"Wand\",   \"item.ore\":\"Ore\"}");
    }

    @Test
    void aMissingDefaultFileIsCreatedFromAnotherLanguage() throws IOException {
        Files.delete(english);
        openTable(italian);

        assertThat(view.table.isMissing("item.wand", "en_us")).isTrue();
        view.listener.onMissingActivated("item.wand", "en_us");

        assertThat(view.questions).singleElement().satisfies(question -> assertThat(question).contains("it_it value"));
        assertThat(Files.readString(english)).isEqualTo("""
                {
                  "item.wand": "Bacchetta"
                }
                """);
    }

    @Test
    void filesWithJsonErrorsAreReportedAndNotEdited() throws IOException {
        String broken = """
                {
                  "item.wand": "Bacchetta",
                }
                """;
        Files.writeString(italian, broken);
        openTable(english);

        assertThat(view.notice).contains("it_it.json has JSON errors");
        view.listener.onMissingActivated("item.ore", "it_it");

        assertThat(Files.readString(italian)).isEqualTo(broken);
        assertThat(view.notice).contains("fix them in the Raw view");
    }

    @Test
    void newFilesOnDiskReachAnOpenTable() throws IOException {
        openTable(english);

        Files.writeString(lang.resolve("fr_fr.json"), "{\"item.wand\": \"Baguette\"}");
        presenter.filesChanged();

        assertThat(view.table.languages()).containsExactly("en_us", "fr_fr", "it_it");
    }

    // ---- translation keys Ctrl+clicked in text components ----

    @Test
    void aTranslatedKeyOpensTheDefaultLanguageFileAtTheKey() {
        presenter.translationKeyActivated("item.ore");

        assertThat(host.opened).isEqualTo(english);
        assertThat(host.line).isEqualTo(3);
        assertThat(view.asked).isNull();
    }

    @Test
    void anUntranslatedKeyAsksForItsValueAndAddsItToTheNamespaceTheKeyNames() throws IOException {
        Path brt = Files.createDirectories(dir.resolve("resourcepack/assets/brt"));

        presenter.translationKeyActivated("item.brt.minigun");

        assertThat(view.asked).contains("\"item.brt.minigun\" has no en_us translation")
                .contains("assets/brt/lang/en_us.json").endsWith("[Minigun]");
        assertThat(Files.readString(brt.resolve("lang/en_us.json")))
                .isEqualTo("""
                        {
                          "item.brt.minigun": "Minigun"
                        }
                        """);
        assertThat(host.status).isEqualTo("Added \"item.brt.minigun\" to assets/brt/lang/en_us.json");
        assertThat(host.opened).isNull();
    }

    @Test
    void withoutANamedNamespaceTheKeyGoesToAnExistingDefaultLanguageFile() throws IOException {
        Files.createDirectories(dir.resolve("resourcepack/assets/aaa"));

        presenter.translationKeyActivated("gui.title");

        assertThat(Files.readString(english)).endsWith("""
                  "item.ore": "Ore",
                  "gui.title": "Minigun"
                }
                """);
    }

    @Test
    void cancellingThePromptWritesNothing() throws IOException {
        view.reply = null;

        presenter.translationKeyActivated("gui.title");

        assertThat(Files.readString(english)).doesNotContain("gui.title");
        assertThat(host.status).isNull();
    }

    @Test
    void withoutAResourcePackTheKeyCannotBeAdded() {
        host.packs.clear();

        presenter.translationKeyActivated("gui.title");

        assertThat(view.asked).isNull();
        assertThat(host.status).contains("no resource pack");
    }
}
