package com.asdrucorp.intellip.presenter;

import com.asdrucorp.intellip.language.CompletionResult;
import com.asdrucorp.intellip.language.Diagnostic;
import com.asdrucorp.intellip.language.LanguageSupport;
import com.asdrucorp.intellip.language.SemanticToken;
import com.asdrucorp.intellip.language.sounds.SoundEntry;
import com.asdrucorp.intellip.language.sounds.SoundEvent;
import com.asdrucorp.intellip.language.symbol.ProjectSymbols;
import com.asdrucorp.intellip.minecraft.LauncherSoundsTest;
import com.asdrucorp.intellip.presenter.SoundsView.SoundChoice;
import com.asdrucorp.intellip.presenter.SoundsView.SoundChoice.Source;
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

class SoundsPresenterTest {

    static final class FakeView implements SoundsView {
        Listener listener;
        boolean switchVisible;
        Mode mode;
        List<SoundEvent> events;
        boolean editable;
        String selected;
        String notice;
        Suggestions suggestions;
        List<SoundChoice> choices = List.of();
        String choicesStatus;
        SoundEntry previewing;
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
        public void showMode(Mode mode) {
            this.mode = mode;
        }

        @Override
        public void showEvents(List<SoundEvent> events, boolean editable) {
            this.events = events;
            this.editable = editable;
        }

        @Override
        public void select(String name) {
            selected = name;
        }

        @Override
        public void setNotice(String notice) {
            this.notice = notice;
        }

        @Override
        public void setSuggestions(Suggestions suggestions) {
            this.suggestions = suggestions;
        }

        @Override
        public void setSoundChoices(List<SoundChoice> choices, String status) {
            this.choices = choices;
            this.choicesStatus = status;
        }

        @Override
        public void showPreviewing(SoundEntry sound) {
            previewing = sound;
        }

        @Override
        public boolean confirm(String title, String message, String confirmLabel) {
            questions.add(message);
            return answer;
        }

        @Override
        public void applyTheme(Theme theme) {
        }
    }

    /** The open tabs: text by file; replacing text tells the presenter, as the editor does. */
    final class FakeDocuments implements SoundsPresenter.Documents {
        final Map<Path, String> texts = new HashMap<>();

        @Override
        public Optional<String> text(Path file) {
            return Optional.ofNullable(texts.get(file));
        }

        @Override
        public boolean replaceText(Path file, String text) {
            if (!texts.containsKey(file)) {
                return false;
            }
            texts.put(file, text);
            presenter.textChanged(text);
            return true;
        }
    }

    static final class FakeHost implements SoundsPresenter.Host {
        final List<Path> packs = new ArrayList<>();
        Path gameDirectory;
        final List<String> translations = new ArrayList<>();
        final List<String> statuses = new ArrayList<>();
        int line;

        @Override
        public List<Path> resourcePacks() {
            return packs;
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
                    return registry.equals("minecraft:sound_event")
                            ? List.of("minecraft:entity.zombie.ambient", "minecraft:block.note_block.harp") : List.of();
                }

                @Override
                public List<String> vanillaTranslationKeys() {
                    return List.of("block.minecraft.stone", "subtitles.entity.zombie.ambient");
                }

                @Override
                public ProjectSymbols projectSymbols() {
                    return ProjectSymbols.EMPTY.withTranslations(List.of("subtitles.demo.roar"));
                }
            };
        }

        @Override
        public Path gameDirectory() {
            return gameDirectory;
        }

        @Override
        public void translationKeyActivated(String key) {
            translations.add(key);
        }

        @Override
        public void showLine(int line) {
            this.line = line;
        }

        @Override
        public void showStatus(String message) {
            statuses.add(message);
        }
    }

    private final FakeView view = new FakeView();
    private final FakeDocuments documents = new FakeDocuments();
    private final FakeHost host = new FakeHost();
    private final SoundPresenterTest.FakeOutput output = new SoundPresenterTest.FakeOutput();
    private final SoundsPresenter presenter = new SoundsPresenter(output, Runnable::run, Runnable::run);

    @TempDir
    Path dir;
    private Path pack;
    private Path sounds;

    @BeforeEach
    void setUp() {
        presenter.attach(view, documents, host);
        pack = dir.resolve("resourcepack");
        host.packs.add(pack);
        sounds = pack.resolve("assets/demo/sounds.json");
    }

    private void open(String text) {
        documents.texts.put(sounds, text);
        presenter.documentOpened(sounds, text);
    }

    private void openStructured(String text) {
        open(text);
        view.listener.onModeSelected(SoundsView.Mode.STRUCTURED);
    }

    @Test
    void soundsJsonGetsTheSwitchOtherFilesDoNot() {
        open("{}");
        assertThat(view.switchVisible).isTrue();
        assertThat(view.mode).isEqualTo(SoundsView.Mode.RAW);
        assertThat(presenter.claims(sounds)).isTrue();

        view.listener.onModeSelected(SoundsView.Mode.STRUCTURED);
        presenter.documentOpened(pack.resolve("assets/demo/lang/en_us.json"), "{}");

        assertThat(view.switchVisible).isFalse();
        assertThat(view.mode).isEqualTo(SoundsView.Mode.RAW);

        presenter.documentOpened(sounds, "{}");
        assertThat(view.mode).as("the mode stays as picked").isEqualTo(SoundsView.Mode.STRUCTURED);
    }

    @Test
    void structuredModeShowsTheEventsAndFollowsTyping() {
        openStructured("{\"a\": {\"sounds\": [\"demo:a\"]}}");

        assertThat(view.events).extracting(SoundEvent::name).containsExactly("a");
        assertThat(view.editable).isTrue();

        documents.texts.put(sounds, "{\"a\": {}, \"b\": {}");
        presenter.textChanged("{\"a\": {}, \"b\": {}");

        assertThat(view.events).extracting(SoundEvent::name).containsExactly("a", "b");
        assertThat(view.editable).isFalse();
        assertThat(view.notice).contains("JSON errors");
    }

    @Test
    void createdEventIsWrittenThroughTheTabAndSelected() {
        openStructured("{\n  \"a\": {\"sounds\": []}\n}\n");

        view.listener.onEventCreated(new SoundEvent("b", false, "subtitles.demo.b",
                List.of(SoundEntry.of("demo:b", false))));

        assertThat(documents.texts.get(sounds)).isEqualTo("""
                {
                  "a": {"sounds": []},
                  "b": {
                    "sounds": [
                      "demo:b"
                    ],
                    "subtitle": "subtitles.demo.b"
                  }
                }
                """);
        assertThat(view.events).extracting(SoundEvent::name).containsExactly("a", "b");
        assertThat(view.selected).isEqualTo("b");
    }

    @Test
    void namesAreChecked() {
        openStructured("{\"a\": {}}");

        assertThat(view.listener.nameProblem("", null)).isNotNull();
        assertThat(view.listener.nameProblem("Bad Name", null)).contains("lowercase");
        assertThat(view.listener.nameProblem("a", null)).contains("already");
        assertThat(view.listener.nameProblem("a", "a")).isNull();
        assertThat(view.listener.nameProblem("entity.demo/roar-1", null)).isNull();

        view.listener.onEventCreated(new SoundEvent("a", false, null, List.of()));
        assertThat(documents.texts.get(sounds)).isEqualTo("{\"a\": {}}");
        assertThat(view.notice).contains("already");
    }

    @Test
    void editsAndRenamesRewriteTheEvent() {
        openStructured("{\"a\": {\"sounds\": [\"demo:a\"]}}");

        view.listener.onEventChanged("a", new SoundEvent("c", true, null, List.of(SoundEntry.of("demo:a", false))));

        assertThat(documents.texts.get(sounds)).isEqualTo(
                "{\"c\": {\n  \"replace\": true,\n  \"sounds\": [\n    \"demo:a\"\n  ]\n}}");
        assertThat(view.selected).isEqualTo("c");
    }

    @Test
    void deleteAsksFirst() {
        openStructured("{\"a\": {}, \"b\": {}}");

        view.answer = false;
        view.listener.onEventDeleted("a");
        assertThat(documents.texts.get(sounds)).isEqualTo("{\"a\": {}, \"b\": {}}");

        view.answer = true;
        view.listener.onEventDeleted("a");
        assertThat(view.questions).hasSize(2);
        assertThat(documents.texts.get(sounds)).isEqualTo("{\"b\": {}}");
    }

    @Test
    void pickerOffersTheProjectsAndTheGamesSounds() throws IOException {
        Files.createDirectories(pack.resolve("assets/demo/sounds/mob"));
        Files.writeString(pack.resolve("assets/demo/sounds/mob/roar.ogg"), "");
        host.gameDirectory = LauncherSoundsTest.install(dir.resolve("game"));

        openStructured("{\"roar\": {\"subtitle\": \"subtitles.demo.roar\"}}");

        assertThat(view.choicesStatus).isNull();
        assertThat(view.choices).contains(
                new SoundChoice("demo:roar", Source.PROJECT_EVENT, "subtitles.demo.roar"),
                new SoundChoice("demo:mob/roar", Source.PROJECT_FILE, "resourcepack"),
                new SoundChoice("minecraft:entity.zombie.ambient", Source.VANILLA_EVENT,
                        "subtitles.entity.zombie.ambient"),
                new SoundChoice("minecraft:block.note_block.harp", Source.VANILLA_EVENT, ""),
                new SoundChoice("minecraft:mob/zombie/say1", Source.VANILLA_FILE, ""));
    }

    @Test
    void suggestionsOfferSubtitlesAndForMinecraftTheVanillaEvents() {
        openStructured("{}");

        assertThat(view.suggestions.namespace()).isEqualTo("demo");
        assertThat(view.suggestions.eventNames()).isEmpty();
        assertThat(view.suggestions.projectTranslations()).containsExactly("subtitles.demo.roar");
        assertThat(view.suggestions.vanillaTranslations()).containsExactly("subtitles.entity.zombie.ambient");

        Path vanilla = pack.resolve("assets/minecraft/sounds.json");
        documents.texts.put(vanilla, "{}");
        presenter.documentOpened(vanilla, "{}");

        assertThat(view.suggestions.eventNames()).containsExactly("block.note_block.harp", "entity.zombie.ambient");
    }

    @Test
    void previewPlaysTheFileAnEventNames() throws IOException {
        SoundPresenterTest.copy("beep.ogg", pack.resolve("assets/demo/sounds/beep.ogg"));
        openStructured("{\"beep\": {\"sounds\": [\"demo:beep\"]}}");

        view.listener.onPreview(SoundEntry.of("demo:beep", true).withVolume(0.5));

        assertThat(output.last().playing).isTrue();
        assertThat(output.last().volume).isEqualTo(0.5);
        assertThat(view.previewing).isEqualTo(SoundEntry.of("demo:beep", true).withVolume(0.5));

        output.last().end();
        assertThat(view.previewing).isNull();
        assertThat(output.last().closed).isTrue();
    }

    @Test
    void previewOfAMissingSoundSaysSo() {
        openStructured("{}");

        view.listener.onPreview(SoundEntry.of("demo:nothing", false));

        assertThat(output.opened).isEmpty();
        assertThat(host.statuses.getLast()).contains("Cannot play demo:nothing");
    }

    @Test
    void subtitleTranslationAndShowInRawGoToTheHost() {
        openStructured("{\n  \"a\": {},\n  \"b\": {}\n}");

        view.listener.onTranslationRequested(" subtitles.demo.a ");
        view.listener.onShowInRaw("b");

        assertThat(host.translations).containsExactly("subtitles.demo.a");
        assertThat(view.mode).isEqualTo(SoundsView.Mode.RAW);
        assertThat(host.line).isEqualTo(3);
    }
}
