package com.asdrucorp.intellip.presenter;

import com.asdrucorp.intellip.language.lang.LangDocument;
import com.asdrucorp.intellip.language.lang.LangFile;
import com.asdrucorp.intellip.language.lang.TranslationTable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.stream.Stream;

/**
 * Drives the {@link TranslationView}: offers a Raw / Table switch for resource pack language files
 * ({@code assets/<namespace>/lang/<language>.json}) and, in Table mode, shows every language of the open file's folder
 * side by side, with missing translations marked. Edits from the table go to the language's file as the smallest text
 * change: through its editor tab when it is open (then saved, as leaving a tab would), else straight to disk. The mode
 * stays as picked across files, like misode's.
 *
 * <p>It also follows translation keys Ctrl+clicked in text components ({@link #translationKeyActivated}): to the
 * default language's file at the key, or, for a key no pack translates yet, asking for its value and adding it.
 */
@Component
public class TranslationPresenter implements TranslationView.Listener, EditorPresenter.DocumentObserver {

    private static final Logger log = LoggerFactory.getLogger(TranslationPresenter.class);

    /** The editor's open documents, so the table reads and edits what the tabs show rather than the disk behind them. */
    public interface Documents {
        /** The text of {@code file}'s editor tab, or empty if no tab has it open. */
        Optional<String> text(Path file);

        /** Replaces the text of {@code file}'s tab as the smallest edit and saves it; false if no tab has it open. */
        boolean replaceText(Path file, String text);
    }

    /** The rest of the IDE: the project's resource packs, and the editor to open files in. */
    public interface Host {
        /** The open project's resource pack folders (each holding {@code assets/}), first one first. */
        List<Path> resourcePacks();

        /** Opens {@code file} in the editor at a 1-based {@code line} (0: wherever it was). */
        void openFile(Path file, int line);

        /** A short message for the status bar. */
        void showStatus(String message);
    }

    // Touched on the UI thread only.
    private TranslationView view;
    private Documents documents;
    private Host host;
    private TranslationView.Mode mode = TranslationView.Mode.RAW;
    /** The open language file, or null when the active document is not one. */
    private LangFile file;
    private TranslationTable table = TranslationTable.EMPTY;
    /** Set while an edit from the table is applied, whose text change needs no second reload. */
    private boolean applying;

    /** Binds the view, the documents it reads and edits, and the host. Must be called on the UI thread. */
    public void attach(TranslationView view, Documents documents, Host host) {
        this.view = view;
        this.documents = documents;
        this.host = host;
        view.setListener(this);
        view.setModeSwitch(false, null);
        view.showMode(TranslationView.Mode.RAW);
    }

    @Override
    public void documentOpened(Path opened, String text) {
        file = LangFile.of(opened).orElse(null);
        if (file == null) {
            view.setModeSwitch(false, null);
            view.showMode(TranslationView.Mode.RAW);
            return;
        }
        view.setModeSwitch(true, "Translations of every language in " + file.folder());
        view.showMode(mode);
        if (mode == TranslationView.Mode.TABLE) {
            reload();
        }
    }

    @Override
    public void textChanged(String text) {
        if (!applying && showsTable()) {
            reload();
        }
    }

    /** Files of the project changed on disk (added, removed or edited elsewhere). Must be called on the UI thread. */
    public void filesChanged() {
        if (showsTable()) {
            reload();
        }
    }

    @Override
    public void onModeSelected(TranslationView.Mode selected) {
        mode = selected;
        view.showMode(selected);
        if (showsTable()) {
            reload();
        }
    }

    @Override
    public void onValueEdited(String key, String language, String value) {
        if (file != null && !value.equals(table.value(key, language))) {
            set(key, language, value);
        }
    }

    @Override
    public void onMissingActivated(String key, String language) {
        Optional<TranslationTable.Fill> fill = table.fillFor(key, language);
        if (file == null || fill.isEmpty()) {
            return;
        }
        String value = fill.get().value();
        String question = language + " has no translation for \"" + key + "\".\n\nAdd the " + fill.get().language()
                + " value \"" + abbreviate(value) + "\"?";
        if (view.confirm("Add translation", question, "Add")) {
            set(key, language, value);
        }
    }

    /**
     * A translation key was Ctrl+clicked in a text component. Opens the default language's file of the project's
     * resource packs that translates it, at the key; for a key none translates, asks for its value and adds it to the
     * default language's file of the namespace the key names (else the first one), creating that file if needed.
     */
    public void translationKeyActivated(String key) {
        List<Path> namespaces = namespaceFolders();
        List<Path> files = namespaces.stream().map(TranslationPresenter::defaultLangFile)
                .filter(Files::isRegularFile).toList();
        for (Path candidate : files) {
            try {
                LangDocument document = LangDocument.parse(read(candidate));
                if (document.entries().containsKey(key)) {
                    host.openFile(candidate, document.lineOf(key));
                    return;
                }
            } catch (IOException e) {
                log.warn("Cannot read {}", candidate, e);
            }
        }
        List<Path> translated = namespaces.stream().filter(folder -> files.contains(defaultLangFile(folder))).toList();
        Optional<Path> namespace = named(namespaces, key).or(() -> preferred(translated))
                .or(() -> preferred(namespaces));
        if (namespace.isEmpty()) {
            host.showStatus("Cannot add \"" + key + "\": the project has no resource pack with an assets/<namespace> folder");
            return;
        }
        Path target = defaultLangFile(namespace.get());
        String shown = "assets/" + namespace.get().getFileName() + "/lang/" + target.getFileName();
        Optional<String> value = view.ask("Add translation", "\"" + key + "\" has no " + LangFile.DEFAULT_LANGUAGE
                + " translation.\n\nAdd it to " + shown + " as:", LangDocument.suggestValue(key));
        if (value.isEmpty()) {
            return;
        }
        String problem = write(target, key, value.get());
        host.showStatus(problem != null ? problem : "Added \"" + key + "\" to " + shown);
        if (problem == null) {
            filesChanged();
        }
    }

    /** The {@code assets/<namespace>} folders of the project's resource packs, sorted within each pack. */
    private List<Path> namespaceFolders() {
        List<Path> folders = new ArrayList<>();
        for (Path pack : host.resourcePacks()) {
            try (Stream<Path> namespaces = Files.list(pack.resolve("assets"))) {
                namespaces.filter(Files::isDirectory).sorted().forEach(folders::add);
            } catch (IOException e) {
                log.debug("Cannot list {}", pack.resolve("assets"), e);
            }
        }
        return folders;
    }

    private static Path defaultLangFile(Path namespace) {
        return namespace.resolve("lang").resolve(LangFile.DEFAULT_LANGUAGE + ".json");
    }

    /** The namespace a key names ({@code item.brt.minigun} → {@code brt}) among {@code namespaces}. */
    private static Optional<Path> named(List<Path> namespaces, String key) {
        List<String> parts = List.of(key.split("\\."));
        return namespaces.stream().filter(folder -> parts.contains(folder.getFileName().toString())).findFirst();
    }

    /** The first of {@code namespaces} that is not {@code minecraft}, else the first. */
    private static Optional<Path> preferred(List<Path> namespaces) {
        return namespaces.stream().filter(folder -> !folder.getFileName().toString().equals("minecraft")).findFirst()
                .or(() -> namespaces.stream().findFirst());
    }

    private boolean showsTable() {
        return file != null && mode == TranslationView.Mode.TABLE;
    }

    /** Writes {@code value} for {@code key} into {@code language}'s file (created if missing), then shows the result. */
    private void set(String key, String language, String value) {
        String problem = write(file.fileOf(language), key, value);
        if (problem != null) {
            view.setNotice(problem);
            return;
        }
        reload();
    }

    /**
     * Writes {@code value} for {@code key} into the language file {@code target}, through its tab if it is open, creating
     * the file and its folder if missing. Returns what went wrong, or null.
     */
    private String write(Path target, String key, String value) {
        String name = target.getFileName().toString();
        String text;
        try {
            text = read(target);
        } catch (IOException e) {
            return "Cannot read " + name + ": " + e.getMessage();
        }
        LangDocument document = LangDocument.parse(text);
        if (!document.valid()) {
            return name + " has JSON errors: fix them in the Raw view first";
        }
        String changed = document.with(key, value);
        applying = true;
        try {
            if (!documents.replaceText(target, changed)) {
                Files.createDirectories(target.getParent());
                Files.writeString(target, changed, StandardCharsets.UTF_8);
            }
        } catch (IOException e) {
            log.warn("Cannot write {}", target, e);
            return "Cannot write " + name + ": " + e.getMessage();
        } finally {
            applying = false;
        }
        return null;
    }

    /** Reads every language of the folder (open tabs as they show, other files from disk) and shows the table. */
    private void reload() {
        Map<String, String> texts = new TreeMap<>();
        String problem = null;
        try (Stream<Path> files = Files.list(file.folder())) {
            for (Path path : files.filter(Files::isRegularFile).sorted().toList()) {
                Optional<String> language = LangFile.languageOf(path);
                if (language.isPresent()) {
                    texts.put(language.get(), read(path));
                }
            }
        } catch (IOException e) {
            problem = "Cannot read " + file.folder().getFileName() + ": " + e.getMessage();
        }
        texts.putIfAbsent(file.language(), documents.text(file.file()).orElse(""));
        table = TranslationTable.of(texts, LangFile.DEFAULT_LANGUAGE);
        view.showTable(table, file.language());
        if (problem == null && !table.invalid().isEmpty()) {
            problem = String.join(", ", table.invalid().stream().map(language -> language + ".json").toList())
                    + (table.invalid().size() == 1 ? " has" : " have")
                    + " JSON errors: the table may miss some of its translations and cannot edit it";
        }
        view.setNotice(problem);
    }

    private String read(Path path) throws IOException {
        Optional<String> open = documents.text(path);
        if (open.isPresent()) {
            return open.get();
        }
        return Files.exists(path) ? Files.readString(path, StandardCharsets.UTF_8).replace("\r\n", "\n") : "";
    }

    private static String abbreviate(String value) {
        String line = TranslationTable.toCell(value);
        return line.length() > 80 ? line.substring(0, 79) + "…" : line;
    }
}
