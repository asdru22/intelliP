package com.asdrucorp.intellip.presenter;

import com.asdrucorp.intellip.language.LanguageSupport;
import com.asdrucorp.intellip.language.Languages;
import com.asdrucorp.intellip.language.LanguagesProvider;
import com.asdrucorp.intellip.language.lang.LangFile;
import com.asdrucorp.intellip.language.sounds.SoundsFile;
import com.asdrucorp.intellip.language.symbol.ProjectSymbols;
import com.asdrucorp.intellip.language.symbol.SymbolIndex;
import com.asdrucorp.intellip.minecraft.MinecraftDataChangedEvent;
import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Keeps the index of the objectives, tags, storages, macro parameters, teams, boss bars and other names the open
 * project's functions name ({@link SymbolIndex}), the text components of its JSON files and the sound events its resource
 * packs' {@code sounds.json} files define. Files are read off the UI thread, and read again only when their size or modification
 * time changed; the text of open tabs wins over the disk, so the index follows typing. Work is debounced and done one
 * pass at a time.
 *
 * <p>The listener gets the {@linkplain SymbolIndex#summary() summary} on the UI thread, and only when it changed;
 * {@link #index()} answers go to definition and find usages.
 */
@Component
public class SymbolIndexer {

    private static final Logger log = LoggerFactory.getLogger(SymbolIndexer.class);
    private static final String FUNCTION_EXTENSION = ".mcfunction";
    /** JSON files name objectives and storages too, in their text components. */
    private static final String JSON_EXTENSION = ".json";
    /** Larger files are not indexed, as the editor does not open them either. */
    private static final long MAX_FILE_BYTES = 4L * 1024 * 1024;

    /** What a file was when it was last read. */
    private record Stamp(long size, long modified) {
    }

    private final LanguagesProvider languages;
    private final UiExecutor ui;
    private final Debouncer passes;
    /** The text of each open tab, by file: indexed instead of the disk. */
    private final Map<Path, String> open = new ConcurrentHashMap<>();

    /** The active version's language once it changed; until then {@link #languages}' (read when a pass runs). */
    private volatile Languages language;
    private volatile List<Path> packs = List.of();
    private volatile List<String> files = List.of();
    private volatile Supplier<List<Path>> resourcePacks = List::of;
    /** The keys of each lang file read from disk, with the stamp it had then. */
    private final Map<Path, Stamp> langStamps = new HashMap<>();
    private final Map<Path, Set<String>> langKeys = new HashMap<>();
    private volatile Consumer<ProjectSymbols> listener = symbols -> { };
    private volatile SymbolIndex index = SymbolIndex.EMPTY;
    /** Touched only by passes, which the debouncer runs one at a time. */
    private final Map<Path, Stamp> stamps = new HashMap<>();
    private ProjectSymbols published;

    @Autowired
    public SymbolIndexer(LanguagesProvider languages, UiExecutor ui) {
        this(languages, ui, Debouncer.delayed(Duration.ofMillis(300), "symbol-index"));
    }

    SymbolIndexer(LanguagesProvider languages, UiExecutor ui, Debouncer passes) {
        this.languages = languages;
        this.ui = ui;
        this.passes = passes;
    }

    /** Receives the project's symbols whenever they change, on the UI thread. */
    public void setListener(Consumer<ProjectSymbols> listener) {
        this.listener = listener;
    }

    /** The index as of the last pass: where each symbol is mentioned. */
    public SymbolIndex index() {
        return index;
    }

    /**
     * The project's data packs were scanned: their folders and the files below their {@code data/} folders (relative to
     * it). Files that changed since they were last read are read again. Any thread.
     */
    public void projectScanned(List<Path> dataPacks, List<String> dataFiles) {
        packs = List.copyOf(dataPacks);
        files = List.copyOf(dataFiles);
        refresh();
    }

    /**
     * Where the project's resource packs are (folders holding {@code assets/}), asked at each pass: the keys of their
     * lang files ({@code assets/<ns>/lang/<language>.json}) become the project's translation keys, the keys of their
     * {@code assets/<ns>/sounds.json} its sound events.
     */
    public void setResourcePacks(Supplier<List<Path>> resourcePacks) {
        this.resourcePacks = resourcePacks;
    }

    /** An open file's text changed in the editor, or its tab closed. */
    @EventListener
    public void onTextChanged(EditorEvent.TextChanged event) {
        documentChanged(event.file(), event.text());
    }

    /** The text of {@code file}'s tab changed, or its tab closed ({@code text} null): the disk counts again. */
    public void documentChanged(Path file, String text) {
        if (file == null || !file.getFileName().toString().endsWith(FUNCTION_EXTENSION) && LangFile.of(file).isEmpty()
                && SoundsFile.of(file).isEmpty()) {
            return;
        }
        Path normalized = file.toAbsolutePath().normalize();
        if (text == null) {
            open.remove(normalized);
        } else if (text.equals(open.put(normalized, text))) {
            return;
        }
        refresh();
    }

    /** Indexes again what changed. */
    public void refresh() {
        passes.submit(this::pass);
    }

    @EventListener
    public void onMinecraftDataChanged(MinecraftDataChangedEvent event) {
        language = event.languages();
        passes.submit(() -> {
            // Another grammar reads commands differently: everything is read again.
            stamps.clear();
            index = SymbolIndex.EMPTY;
            pass();
        });
    }

    private void pass() {
        Languages support = language != null ? language : languages.languages();
        Set<Path> functions = functionFiles();
        functions.addAll(open.keySet().stream().filter(file -> packs.stream()
                .anyMatch(pack -> file.startsWith(pack.toAbsolutePath().normalize().resolve("data")))).toList());
        functions.addAll(soundsFiles());
        SymbolIndex next = index.retain(functions::contains);
        stamps.keySet().retainAll(functions);
        for (Path file : functions) {
            String text = open.get(file);
            Stamp stamp = null;
            if (text == null) {
                stamp = stamp(file);
                if (stamp == null) {
                    next = next.without(file);
                    stamps.remove(file);
                    continue;
                }
                if (stamp.equals(stamps.get(file)) && next.contains(file)) {
                    continue;
                }
                text = read(file, stamp);
                if (text == null) {
                    next = next.without(file);
                    continue;
                }
            }
            try {
                LanguageSupport fileSupport = support.forFile(file.toString());
                next = next.with(file, SymbolIndex.occurrences(file, text, fileSupport.symbols(text)));
            } catch (RuntimeException e) {
                log.debug("Cannot index the symbols of {}", file, e);
                next = next.without(file);
            }
            if (stamp != null) {
                stamps.put(file, stamp);
            } else {
                // An open tab's text is not the disk's: read the file again once the tab closes.
                stamps.remove(file);
            }
        }
        index = next;
        ProjectSymbols summary = next.summary().withTranslations(translations());
        if (summary.equals(published)) {
            return;
        }
        published = summary;
        Consumer<ProjectSymbols> target = listener;
        ui.execute(() -> target.accept(summary));
    }

    /** The keys of every lang file of the project's resource packs: an open tab's text wins over the disk. */
    private Set<String> translations() {
        Set<String> keys = new TreeSet<>();
        Set<Path> seen = new LinkedHashSet<>();
        for (Path pack : resourcePacks.get()) {
            Path assets = pack.toAbsolutePath().normalize().resolve("assets");
            try (var namespaces = Files.newDirectoryStream(assets, Files::isDirectory)) {
                for (Path namespace : namespaces) {
                    Path lang = namespace.resolve("lang");
                    if (!Files.isDirectory(lang)) {
                        continue;
                    }
                    try (var languages = Files.newDirectoryStream(lang, "*.json")) {
                        for (Path file : languages) {
                            seen.add(file.normalize());
                        }
                    }
                }
            } catch (IOException e) {
                log.debug("Cannot list the lang files of {}", pack, e);
            }
        }
        open.keySet().stream().filter(file -> LangFile.of(file).isPresent()).forEach(seen::add);
        langStamps.keySet().retainAll(seen);
        langKeys.keySet().retainAll(seen);
        for (Path file : seen) {
            String text = open.get(file);
            if (text != null) {
                keys.addAll(langKeys(text));
                langStamps.remove(file);
                continue;
            }
            Stamp stamp = stamp(file);
            if (stamp == null) {
                continue;
            }
            if (!stamp.equals(langStamps.get(file))) {
                String read = read(file, stamp);
                langKeys.put(file, read == null ? Set.of() : langKeys(read));
                langStamps.put(file, stamp);
            }
            keys.addAll(langKeys.getOrDefault(file, Set.of()));
        }
        return keys;
    }

    /** The keys of a lang file's text; none when it is no JSON object. */
    private static Set<String> langKeys(String text) {
        try {
            JsonElement root = JsonParser.parseString(text);
            return root.isJsonObject() ? Set.copyOf(root.getAsJsonObject().keySet()) : Set.of();
        } catch (RuntimeException e) {
            return Set.of();
        }
    }

    /**
     * The sound definitions ({@code assets/<ns>/sounds.json}) of the project's resource packs, on disk or open: their keys
     * are the project's sound events.
     */
    private Set<Path> soundsFiles() {
        Set<Path> found = new LinkedHashSet<>();
        List<Path> assetFolders = new ArrayList<>();
        for (Path pack : resourcePacks.get()) {
            Path assets = pack.toAbsolutePath().normalize().resolve("assets");
            assetFolders.add(assets);
            try (var namespaces = Files.newDirectoryStream(assets, Files::isDirectory)) {
                for (Path namespace : namespaces) {
                    Path sounds = namespace.resolve(SoundsFile.FILE_NAME).normalize();
                    if (Files.isRegularFile(sounds)) {
                        found.add(sounds);
                    }
                }
            } catch (IOException e) {
                log.debug("Cannot list the sound definitions of {}", pack, e);
            }
        }
        open.keySet().stream().filter(file -> SoundsFile.of(file).isPresent()
                && assetFolders.stream().anyMatch(file::startsWith)).forEach(found::add);
        return found;
    }

    /** The function and JSON files of the project's data packs, as last scanned. */
    private Set<Path> functionFiles() {
        Set<Path> found = new LinkedHashSet<>();
        List<Path> currentPacks = packs;
        for (String file : files) {
            if (!file.endsWith(FUNCTION_EXTENSION) && !file.endsWith(JSON_EXTENSION)) {
                continue;
            }
            for (Path pack : currentPacks) {
                Path data = pack.toAbsolutePath().normalize().resolve("data");
                Path resolved = data.resolve(file).normalize();
                if (resolved.startsWith(data) && (open.containsKey(resolved) || Files.isRegularFile(resolved))) {
                    found.add(resolved);
                    break;
                }
            }
        }
        return found;
    }

    private static Stamp stamp(Path file) {
        try {
            BasicFileAttributes attributes = Files.readAttributes(file, BasicFileAttributes.class);
            return attributes.isRegularFile() ? new Stamp(attributes.size(), attributes.lastModifiedTime().toMillis()) : null;
        } catch (IOException e) {
            return null;
        }
    }

    private static String read(Path file, Stamp stamp) {
        if (stamp.size() > MAX_FILE_BYTES) {
            return null;
        }
        try {
            return Files.readString(file, StandardCharsets.UTF_8).replace("\r\n", "\n");
        } catch (IOException e) {
            log.debug("Cannot read {} for the symbol index", file, e);
            return null;
        }
    }
}
