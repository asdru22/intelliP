package com.asdrucorp.intellip.presenter;

import com.asdrucorp.intellip.language.LanguageSupport;
import com.asdrucorp.intellip.language.sounds.SoundEntry;
import com.asdrucorp.intellip.language.sounds.SoundEvent;
import com.asdrucorp.intellip.language.sounds.SoundsDocument;
import com.asdrucorp.intellip.language.sounds.SoundsFile;
import com.asdrucorp.intellip.minecraft.LauncherSounds;
import com.asdrucorp.intellip.minecraft.MinecraftDataChangedEvent;
import com.asdrucorp.intellip.presenter.SoundsView.SoundChoice;
import com.asdrucorp.intellip.presenter.SoundsView.SoundChoice.Source;
import com.asdrucorp.intellip.sound.OggVorbis;
import com.asdrucorp.intellip.sound.SoundOutput;
import com.asdrucorp.intellip.sound.SoundOutput.Playback;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadLocalRandom;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Drives the {@link SoundsView}: offers a Raw / Structured switch for resource pack sound definitions
 * ({@code assets/<namespace>/sounds.json}) and, in Structured mode, shows the file's events as a list and a form. Every
 * edit rewrites only the event it touches ({@link SoundsDocument}) through the file's editor tab, so undo and saving
 * work as for typing. The mode stays as picked across files, like the translation table's.
 *
 * <p>The sound picker offers the project's own {@code .ogg} files and events and the game's: its sound events (the
 * {@code minecraft:sound_event} registry and the vanilla {@code sounds.json}) and sound files, which only the launcher's
 * installed assets hold ({@link LauncherSounds}). Any of them can be played before it is picked. Subtitles complete from
 * the project's and the game's translation keys, and open or add their translation through the translation table.
 */
@Component
public class SoundsPresenter implements SoundsView.Listener, EditorPresenter.DocumentObserver {

    private static final Logger log = LoggerFactory.getLogger(SoundsPresenter.class);

    /** What the game accepts in an event name (a resource location's path). */
    private static final Pattern EVENT_NAME = Pattern.compile("[a-z0-9_.\\-/]+");
    /** How deep an event naming events is followed to find a file to play. */
    private static final int MAX_EVENT_DEPTH = 8;

    /** The editor's open documents: the structured view edits what the tab shows. */
    public interface Documents {
        /** The text of {@code file}'s editor tab, or empty if no tab has it open. */
        Optional<String> text(Path file);

        /** Replaces the text of {@code file}'s tab as the smallest edit; false if no tab has it open. */
        boolean replaceText(Path file, String text);
    }

    /** The rest of the IDE. */
    public interface Host {
        /** The open project's resource pack folders (each holding {@code assets/}). */
        List<Path> resourcePacks();

        /** The active version's language support with the project's symbols: registries and translation keys. */
        LanguageSupport language();

        /** The Minecraft game directory, whose launcher assets hold the game's sounds; null if unknown. */
        Path gameDirectory();

        /** Opens the translation of {@code key}, or asks for one and adds it. */
        void translationKeyActivated(String key);

        /** Shows the raw text of the open file at a 1-based {@code line}. */
        void showLine(int line);

        /** A short message for the status bar. */
        void showStatus(String message);
    }

    private final SoundOutput output;
    private final UiExecutor ui;
    private final Executor background;

    // Touched on the UI thread only.
    private SoundsView view;
    private Documents documents;
    private Host host;
    private SoundsView.Mode mode = SoundsView.Mode.RAW;
    /** The open sound definitions, or null when the active document is not one. */
    private SoundsFile file;
    private SoundsDocument document;
    /** Set while an edit from the view is applied, whose text change needs no second reload. */
    private boolean applying;
    /** The game version whose sounds {@link #launcher} holds; null for the bundled grammar. */
    private String version;
    private LauncherSounds launcher;
    private boolean launcherLoading;
    private List<SoundChoice> projectChoices = List.of();
    /** Counts choice loads, so an older one finishing late is dropped. */
    private int choicesGeneration;
    private Playback playback;
    private SoundEntry previewing;
    /** Counts previews, so a slow decode of an older one does not play. */
    private int previewGeneration;

    @Autowired
    public SoundsPresenter(SoundOutput output, UiExecutor ui) {
        this(output, ui, Executors.newSingleThreadExecutor(Thread.ofPlatform().name("sounds-json").daemon(true).factory()));
    }

    SoundsPresenter(SoundOutput output, UiExecutor ui, Executor background) {
        this.output = output;
        this.ui = ui;
        this.background = background;
    }

    /** Binds the view, the documents it edits, and the host. Must be called on the UI thread. */
    public void attach(SoundsView view, Documents documents, Host host) {
        this.view = view;
        this.documents = documents;
        this.host = host;
        view.setListener(this);
        view.setModeSwitch(false, null);
        view.showMode(SoundsView.Mode.RAW);
    }

    /** Whether the structured view takes care of {@code path}, so misode's generator for it is not offered. */
    public boolean claims(Path path) {
        return SoundsFile.of(path).isPresent();
    }

    @EventListener
    public void onMinecraftDataChanged(MinecraftDataChangedEvent event) {
        ui.execute(() -> {
            if (!Objects.equals(version, event.version())) {
                version = event.version();
                launcher = null;
            }
            if (showsStructure()) {
                reload();
                loadChoices();
            }
        });
    }

    @Override
    public void documentOpened(Path opened, String text) {
        SoundsFile previous = file;
        file = SoundsFile.of(opened).orElse(null);
        if (file == null) {
            stopPreview();
            view.setModeSwitch(false, null);
            view.showMode(SoundsView.Mode.RAW);
            return;
        }
        view.setModeSwitch(true, "Sound events of " + file.namespace() + " as a list and forms");
        view.showMode(mode);
        if (showsStructure()) {
            reload();
            if (!file.equals(previous)) {
                loadChoices();
            }
        }
    }

    @Override
    public void textChanged(String text) {
        if (!applying && showsStructure()) {
            reload();
        }
    }

    /** Files of the project changed on disk (sounds added, translations added). Must be called on the UI thread. */
    public void filesChanged() {
        if (showsStructure()) {
            reload();
            loadChoices();
        }
    }

    @Override
    public void onModeSelected(SoundsView.Mode selected) {
        mode = selected;
        view.showMode(selected);
        if (showsStructure()) {
            reload();
            loadChoices();
        } else {
            stopPreview();
        }
    }

    @Override
    public String nameProblem(String name, String original) {
        if (name == null || name.isBlank()) {
            return "The event needs a name";
        }
        if (!EVENT_NAME.matcher(name).matches()) {
            return "Only lowercase letters, digits and _ . - / are allowed";
        }
        if (!name.equals(original) && document != null && document.event(name).isPresent()) {
            return "This file already defines \"" + name + "\"";
        }
        return null;
    }

    @Override
    public void onEventCreated(SoundEvent event) {
        if (rejected(event, null)) {
            return;
        }
        if (write(document.with(null, event))) {
            view.select(event.name());
            host.showStatus("Added the sound event " + file.id(event.name()));
        }
    }

    @Override
    public void onEventChanged(String original, SoundEvent event) {
        if (rejected(event, original)) {
            view.showEvents(document == null ? List.of() : document.events(), document != null && document.valid());
            return;
        }
        if (document.event(original).filter(event::equals).isPresent()) {
            return;
        }
        if (write(document.with(original, event)) && !event.name().equals(original)) {
            view.select(event.name());
        }
    }

    @Override
    public void onEventDeleted(String name) {
        if (document == null || !document.valid() || document.event(name).isEmpty()) {
            return;
        }
        if (view.confirm("Delete sound event", "Delete the sound event \"" + name + "\" from " + file.namespace()
                + "/sounds.json?", "Delete")) {
            write(document.without(name));
        }
    }

    private boolean rejected(SoundEvent event, String original) {
        if (document == null || !document.valid()) {
            view.setNotice("sounds.json has JSON errors: fix them in the Raw view first");
            return true;
        }
        String problem = nameProblem(event.name(), original);
        if (problem != null) {
            view.setNotice(problem);
            return true;
        }
        return false;
    }

    @Override
    public void onTranslationRequested(String key) {
        if (key != null && !key.isBlank()) {
            host.translationKeyActivated(key.strip());
        }
    }

    @Override
    public void onShowInRaw(String name) {
        int line = document == null ? 0 : document.lineOf(name);
        onModeSelected(SoundsView.Mode.RAW);
        if (line > 0) {
            host.showLine(line);
        }
    }

    private boolean showsStructure() {
        return file != null && mode == SoundsView.Mode.STRUCTURED;
    }

    /** Puts {@code text} into the file's tab; false (with a notice) if it has no tab. */
    private boolean write(String text) {
        applying = true;
        boolean written;
        try {
            written = documents.replaceText(file.file(), text);
        } finally {
            applying = false;
        }
        if (!written) {
            view.setNotice("sounds.json is not open in a tab, so it cannot be edited");
            return false;
        }
        reload();
        return true;
    }

    /** Reads the open file as its tab shows it and shows its events. */
    private void reload() {
        String text = documents.text(file.file()).orElseGet(() -> readDisk(file.file()));
        document = SoundsDocument.parse(text);
        view.showEvents(document.events(), document.valid());
        view.setNotice(document.valid() ? null
                : "sounds.json has JSON errors: the list may miss some events and cannot edit them");
        view.setSuggestions(suggestions());
    }

    private SoundsView.Suggestions suggestions() {
        LanguageSupport language = host.language();
        List<String> eventNames = List.of();
        if (file.namespace().equals("minecraft")) {
            Set<String> names = new TreeSet<>();
            language.registryEntries("minecraft:sound_event")
                    .forEach(id -> names.add(id.startsWith("minecraft:") ? id.substring(10) : id));
            if (launcher != null) {
                launcher.events().forEach(event -> names.add(event.name()));
            }
            eventNames = List.copyOf(names);
        }
        List<String> project = language.projectSymbols().translations().stream().sorted().toList();
        List<String> vanilla = language.vanillaTranslationKeys().stream()
                .filter(key -> key.startsWith("subtitles.")).toList();
        return new SoundsView.Suggestions(file.namespace(), eventNames, project, vanilla);
    }

    // ---- Choices for the sound picker ----

    /** Lists the project's sounds and, once per version, reads the game's, off the UI thread; shows what is known. */
    private void loadChoices() {
        int generation = ++choicesGeneration;
        List<Path> packs = host.resourcePacks();
        boolean needLauncher = launcher == null && !launcherLoading;
        if (needLauncher) {
            launcherLoading = true;
        }
        Path gameDirectory = host.gameDirectory();
        String forVersion = version;
        showChoices(launcher == null ? "Reading the game's sounds…" : null);
        background.execute(() -> {
            List<SoundChoice> files = projectFiles(packs);
            ui.execute(() -> {
                if (generation == choicesGeneration) {
                    projectChoices = files;
                    showChoices(launcher == null ? "Reading the game's sounds…" : null);
                }
            });
            if (needLauncher) {
                LauncherSounds read = LauncherSounds.load(gameDirectory, forVersion);
                ui.execute(() -> {
                    launcherLoading = false;
                    if (Objects.equals(forVersion, version)) {
                        launcher = read;
                    }
                    if (file != null) {
                        showChoices(null);
                        view.setSuggestions(suggestions());
                    }
                });
            }
        });
    }

    private void showChoices(String status) {
        if (file == null) {
            return;
        }
        Map<String, SoundChoice> choices = new LinkedHashMap<>();
        if (document != null) {
            for (SoundEvent event : document.events()) {
                put(choices, new SoundChoice(file.id(event.name()), Source.PROJECT_EVENT, subtitleOf(event)));
            }
        }
        projectChoices.forEach(choice -> put(choices, choice));
        LauncherSounds sounds = launcher == null ? LauncherSounds.EMPTY : launcher;
        Set<String> vanillaEvents = new TreeSet<>(host.language().registryEntries("minecraft:sound_event"));
        sounds.events().forEach(event -> vanillaEvents.add("minecraft:" + event.name()));
        for (String id : vanillaEvents) {
            String detail = sounds.event(id).map(SoundsPresenter::subtitleOf).orElse("");
            put(choices, new SoundChoice(id, Source.VANILLA_EVENT, detail));
        }
        for (String id : sounds.files()) {
            put(choices, new SoundChoice(id, Source.VANILLA_FILE, ""));
        }
        String shown = status;
        if (shown == null && launcher != null && launcher.files().isEmpty()) {
            shown = "The game's sound files come from the launcher's assets: none found in "
                    + (host.gameDirectory() == null ? "the game directory" : host.gameDirectory());
        }
        view.setSoundChoices(List.copyOf(choices.values()), shown);
    }

    private static void put(Map<String, SoundChoice> choices, SoundChoice choice) {
        choices.putIfAbsent((choice.source().event() ? "event " : "file ") + choice.name(), choice);
    }

    private static String subtitleOf(SoundEvent event) {
        return event.subtitle() == null ? "" : event.subtitle();
    }

    /** Every {@code assets/<namespace>/sounds/**.ogg} of the project's resource packs, as {@code namespace:path}. */
    static List<SoundChoice> projectFiles(List<Path> packs) {
        List<SoundChoice> choices = new ArrayList<>();
        for (Path pack : packs) {
            Path assets = pack.resolve("assets");
            if (!Files.isDirectory(assets)) {
                continue;
            }
            try (Stream<Path> namespaces = Files.list(assets)) {
                for (Path namespace : namespaces.filter(Files::isDirectory).sorted().toList()) {
                    Path sounds = namespace.resolve("sounds");
                    if (!Files.isDirectory(sounds)) {
                        continue;
                    }
                    try (Stream<Path> files = Files.walk(sounds)) {
                        files.filter(Files::isRegularFile).filter(OggVorbis::isSound).sorted().forEach(sound -> {
                            String path = sounds.relativize(sound).toString().replace('\\', '/');
                            choices.add(new SoundChoice(namespace.getFileName() + ":" + path.substring(0, path.length() - 4),
                                    Source.PROJECT_FILE, String.valueOf(pack.getFileName())));
                        });
                    }
                }
            } catch (IOException e) {
                log.debug("Cannot list the sounds of {}", pack, e);
            }
        }
        return choices;
    }

    // ---- Preview ----

    @Override
    public void onPreview(SoundEntry sound) {
        stopPreview();
        int generation = ++previewGeneration;
        Optional<Path> found = resolve(sound, 0);
        if (found.isEmpty()) {
            host.showStatus("Cannot play " + sound.name() + ": " + (sound.event() ? "no file found for this event"
                    : "no such file in the project's resource packs" + (launcher == null || launcher.files().isEmpty()
                    ? "" : " or the game's sounds")));
            return;
        }
        previewing = sound;
        view.showPreviewing(sound);
        Path path = found.get();
        background.execute(() -> {
            Playback opened;
            try {
                opened = output.open(OggVorbis.read(path).pcm());
            } catch (IOException | RuntimeException e) {
                String message = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
                ui.execute(() -> {
                    if (generation == previewGeneration) {
                        previewEnded();
                        host.showStatus("Cannot play " + sound.name() + ": " + message);
                    }
                });
                return;
            }
            ui.execute(() -> started(generation, opened, sound));
        });
    }

    private void started(int generation, Playback opened, SoundEntry sound) {
        if (generation != previewGeneration) {
            opened.close();
            return;
        }
        playback = opened;
        opened.setVolume(sound.volume() == null ? 1 : Math.clamp(sound.volume(), 0, 1));
        opened.setListener(new Playback.Listener() {
            @Override
            public void positionChanged(long frame) {
            }

            @Override
            public void ended() {
                ui.execute(() -> {
                    if (playback == opened) {
                        stopPreview();
                    }
                });
            }
        });
        opened.play();
    }

    @Override
    public void onStopPreview() {
        stopPreview();
    }

    private void stopPreview() {
        previewGeneration++;
        if (playback != null) {
            Playback old = playback;
            playback = null;
            old.close();
        }
        previewEnded();
    }

    private void previewEnded() {
        if (previewing != null) {
            previewing = null;
            view.showPreviewing(null);
        }
    }

    /** The {@code .ogg} file {@code sound} plays: the project's first, then the game's; an event plays one of its sounds. */
    Optional<Path> resolve(SoundEntry sound, int depth) {
        String id = sound.name().contains(":") ? sound.name() : "minecraft:" + sound.name();
        if (!sound.event()) {
            String namespace = id.substring(0, id.indexOf(':'));
            String path = id.substring(id.indexOf(':') + 1);
            for (Path pack : host.resourcePacks()) {
                Path candidate = pack.resolve("assets").resolve(namespace).resolve("sounds").resolve(path + ".ogg");
                if (Files.isRegularFile(candidate)) {
                    return Optional.of(candidate);
                }
            }
            return launcher == null ? Optional.empty() : launcher.file(id);
        }
        if (depth >= MAX_EVENT_DEPTH) {
            return Optional.empty();
        }
        Optional<SoundEvent> event = Optional.empty();
        if (file != null && document != null && id.startsWith(file.namespace() + ":")) {
            event = document.event(id.substring(file.namespace().length() + 1));
        }
        if (event.isEmpty() && launcher != null) {
            event = launcher.event(id);
        }
        if (event.isEmpty() || event.get().sounds().isEmpty()) {
            return Optional.empty();
        }
        List<SoundEntry> sounds = new ArrayList<>(event.get().sounds());
        Collections.shuffle(sounds, ThreadLocalRandom.current());
        for (SoundEntry candidate : sounds) {
            Optional<Path> found = resolve(candidate, depth + 1);
            if (found.isPresent()) {
                return found;
            }
        }
        return Optional.empty();
    }

    private static String readDisk(Path path) {
        try {
            return Files.exists(path) ? Files.readString(path, StandardCharsets.UTF_8).replace("\r\n", "\n") : "";
        } catch (IOException e) {
            return "";
        }
    }
}
