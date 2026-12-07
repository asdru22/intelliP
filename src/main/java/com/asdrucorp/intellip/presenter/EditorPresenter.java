package com.asdrucorp.intellip.presenter;

import com.asdrucorp.intellip.git.LineChange;
import com.asdrucorp.intellip.git.LineDiff;
import com.asdrucorp.intellip.language.Breadcrumb;
import com.asdrucorp.intellip.language.DataPackLayout;
import com.asdrucorp.intellip.language.Diagnostic;
import com.asdrucorp.intellip.language.DocumentLink;
import com.asdrucorp.intellip.language.ExtractFunction;
import com.asdrucorp.intellip.language.LanguageSupport;
import com.asdrucorp.intellip.language.LanguageSupportProvider;
import com.asdrucorp.intellip.language.symbol.ProjectSymbols;
import com.asdrucorp.intellip.minecraft.MinecraftDataChangedEvent;
import com.asdrucorp.intellip.minecraft.VanillaFilesChangedEvent;
import com.asdrucorp.intellip.misode.JsonSync;
import com.asdrucorp.intellip.pixelart.PixelArtFiles;
import com.asdrucorp.intellip.project.WorldStructures;
import com.asdrucorp.intellip.settings.SidebarWidths;
import com.asdrucorp.intellip.sound.OggVorbis;
import com.asdrucorp.intellip.sound.SoundOutput;
import com.asdrucorp.intellip.structure.AssetSource;
import com.asdrucorp.intellip.structure.NbtIo;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Duration;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executor;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.IntConsumer;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * Drives the {@link EditorTabsView}: one tab, with its own {@link EditorView}, per open document. Each document gets
 * the active language support, is re-analyzed off the UI thread after edits, and gets its diagnostics pushed back.
 * The language support handed to an editor is the active Minecraft version's, extended with the open project's data
 * pack files ({@link #setDataPackFiles}) so completion suggests the project's own functions, advancements, loot tables
 * and tags, and chosen for the document's file ({@link LanguageSupport#forFile}): functions, JSON that knows which kind
 * of data pack file it is, or plain text. PNG files open in a pixel editor instead ({@link PixelEditorPresenter}) and
 * {@code .ogg} files in a sound player ({@link SoundPresenter}), which have no text: for them the text methods answer as
 * if no text were open.
 *
 * <p>The public methods act on the <em>active</em> document, the selected tab's ({@link #text}, {@link #save},
 * {@link #goToLine} …). Like JetBrains IDEs, a modified file is saved when its tab is left or closed. The bundled sample
 * shows in a tab of its own until the first file is opened.
 */
@Component
public class EditorPresenter implements EditorTabsView.Listener {

    /** Follows the active document: which file it is and every change of its text. Called on the UI thread. */
    public interface DocumentObserver {
        /**
         * Another document became active (a file, or null for the sample or when no tab is left, then with an empty
         * text), or the active document's file was renamed or moved.
         */
        void documentOpened(Path file, String text);

        void textChanged(String text);
    }

    /** Receives caret positions (1-based line and column). */
    @FunctionalInterface
    public interface CaretObserver {
        void caretMoved(int line, int column);
    }

    private static final String SAMPLE = "/samples/example.mcfunction";
    private static final String SAMPLE_TITLE = "example.mcfunction";
    /** Larger files are not opened: the editor re-analyzes the whole text on every edit. */
    private static final long MAX_FILE_BYTES = 4L * 1024 * 1024;

    /** One open tab. Fields read by the analysis thread are volatile. */
    private final class Document implements EditorView.Listener {
        final TabView tab;
        /** The code editor, or null for an image or a sound. */
        final EditorView view;
        /** The pixel editor of an image, or null. */
        final PixelEditorPresenter image;
        /** The player of a sound, or null. */
        final SoundPresenter sound;
        /** The preview of a structure, or null. */
        StructurePresenter structure;
        /** The file, or null for the sample. */
        volatile Path file;
        volatile String text;
        /** The text as it is on disk; the document is modified while {@link #text} differs from it. */
        String savedText;
        volatile LanguageSupport language;
        /** The file was deleted: the text stays, but leaving the tab no longer writes it back. */
        boolean deleted;
        /** Needs (re-)analysis. */
        volatile boolean stale;
        /** The text of the last commit its changed lines are marked against, or null for no marks. */
        volatile String baseText;
        /** Its changed lines need working out again. */
        volatile boolean changesStale;
        int problems;
        int line = 1;
        int column = 1;
        /** When it was last activated, to pick the tab to show when the active one closes. */
        long activated;

        Document(TabView tab, EditorView view, PixelEditorPresenter image, SoundPresenter sound, Path file, String text) {
            this.tab = tab;
            this.view = view;
            this.image = image;
            this.sound = sound;
            this.file = file;
            this.text = text;
            this.savedText = text;
        }

        /** A file the user may look at but not change (a vanilla file): never saved. */
        boolean readOnly() {
            Path current = file;
            return current != null && readOnlyFiles.test(current);
        }

        boolean modified() {
            return file != null && !readOnly() && (image != null ? image.modified() : !text.equals(savedText));
        }

        String name() {
            return file == null ? SAMPLE_TITLE : nameOf(file);
        }

        String title() {
            return deleted ? name() + " (deleted)" : name();
        }

        String tooltip() {
            return file == null ? "The bundled sample; not a file" : readOnly() ? file + " (read-only)" : file.toString();
        }

        void showTab() {
            EditorPresenter.this.view.setTab(tab, name(), tooltip(), deleted);
        }

        @Override
        public void onTextChanged(String newText) {
            text = newText;
            if (file != null) {
                textObserver.accept(file, newText);
            }
            scheduleAnalysis(this);
            if (this == active) {
                documentObserver.textChanged(newText);
            }
        }

        @Override
        public void onCaretMoved(int newLine, int newColumn) {
            line = newLine;
            column = newColumn;
            showTabHint(this);
            updateBreadcrumbs(this);
            if (this == active) {
                caretObserver.caretMoved(newLine, newColumn);
            }
        }

        @Override
        public void onLinkActivated(DocumentLink link) {
            linkObserver.accept(link);
        }

        @Override
        public boolean onTabPressed(String newText, int caret) {
            return expandFunctionWord(this, newText, caret);
        }

        @Override
        public boolean canExtractFunction() {
            return !readOnly() && ownFunction(this).isPresent();
        }

        @Override
        public void onExtractFunction(int selectionStart, int selectionEnd) {
            extractFunction(this, selectionStart, selectionEnd);
        }

        @Override
        public boolean canReformat() {
            return !readOnly() && language != null && language.indentsBlocks();
        }

        @Override
        public void onReformat() {
            reformat(this);
        }
    }

    /** Reformat File: the language's formatting of the text, applied as the smallest edit so undo and caret survive. */
    private void reformat(Document document) {
        if (document.readOnly() || document.view == null || document.language == null) {
            return;
        }
        Optional<String> formatted = document.language.format(document.text);
        if (formatted.isEmpty()) {
            messageObserver.accept("Cannot reformat: fix the syntax errors first");
            return;
        }
        JsonSync.edit(document.text, formatted.get())
                .ifPresent(edit -> document.view.replaceRange(edit.start(), edit.end(), edit.replacement()));
    }

    /** The function a document's file is: its id, and the {@code data/} folder of its pack. */
    private record OwnFunction(String id, Path dataFolder, DataPackLayout layout) {
        /** Where the function {@code functionId} of the same pack lives. */
        Optional<Path> file(String functionId) {
            return layout.path(functionId, DataPackLayout.FUNCTION).map(dataFolder::resolve);
        }
    }

    private static Optional<OwnFunction> ownFunction(Document document) {
        Path file = document.file;
        LanguageSupport language = document.language;
        if (file == null || language == null) {
            return Optional.empty();
        }
        DataPackLayout layout = language.dataPackLayout();
        Optional<String> dataPath = layout.dataPath(file.toString());
        Optional<DataPackLayout.ResourceFile> own = dataPath.flatMap(layout::locate)
                .filter(resource -> !resource.tag() && DataPackLayout.FUNCTION.equals(resource.kind().id()));
        if (own.isEmpty()) {
            return Optional.empty();
        }
        Path dataFolder = file;
        for (int i = dataPath.get().split("/").length; i > 0 && dataFolder != null; i--) {
            dataFolder = dataFolder.getParent();
        }
        return dataFolder == null ? Optional.empty() : Optional.of(new OwnFunction(own.get().id(), dataFolder, layout));
    }

    /**
     * Extract Function: asks for the new function's folder, name and commands (the selected lines, in the open
     * function's folder by default), writes it and puts a call to it where the lines were.
     */
    private void extractFunction(Document document, int selectionStart, int selectionEnd) {
        Optional<OwnFunction> found = ownFunction(document);
        if (found.isEmpty() || document.readOnly() || document.view == null) {
            return;
        }
        OwnFunction own = found.get();
        String text = document.text;
        Optional<ExtractFunction.Proposal> proposal = ExtractFunction.propose(text, selectionStart, selectionEnd,
                own.id(), id -> own.file(id).map(Files::exists).orElse(false));
        if (proposal.isEmpty()) {
            messageObserver.accept("Nothing to extract: select lines with commands");
            return;
        }
        ExtractFunction.Proposal lines = proposal.get();
        Optional<EditorView.Extraction> answer = document.view.askExtraction(
                new EditorView.Extraction(lines.folder(), lines.name(), lines.commands()),
                extraction -> checkExtraction(own, extraction));
        if (answer.isEmpty() || !text.equals(document.text)) {
            return;
        }
        EditorView.Extraction extraction = answer.get();
        String problem = checkExtraction(own, extraction).problem();
        if (problem != null) {
            messageObserver.accept("Could not extract: " + problem);
            return;
        }
        String id = ExtractFunction.id(extraction.folder(), extraction.name());
        Path target = own.file(id).orElseThrow();
        try {
            Files.createDirectories(target.getParent());
            Files.writeString(target, ExtractFunction.content(extraction.commands()), StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE_NEW);
        } catch (IOException | RuntimeException e) {
            messageObserver.accept("Could not create " + target.getFileName() + ": " + e.getMessage());
            return;
        }
        document.view.replaceRange(lines.start(), lines.end(), ExtractFunction.call(id, extraction.commands()));
        messageObserver.accept("Extracted to " + id);
    }

    private EditorView.ExtractionCheck checkExtraction(OwnFunction own, EditorView.Extraction extraction) {
        String problem = ExtractFunction.problem(extraction.folder(), extraction.name(), extraction.commands());
        if (problem != null) {
            return new EditorView.ExtractionCheck(problem, "");
        }
        String id = ExtractFunction.id(extraction.folder(), extraction.name());
        Optional<Path> target = own.file(id);
        if (target.isEmpty()) {
            return new EditorView.ExtractionCheck("Not a function id: " + id, "");
        }
        Path root = projectRoot.get().orElse(null);
        Path shown = root != null && target.get().startsWith(root) ? root.relativize(target.get()) : target.get();
        String file = shown.toString().replace('\\', '/');
        if (Files.exists(target.get())) {
            return new EditorView.ExtractionCheck("Function " + id + " already exists", file);
        }
        return new EditorView.ExtractionCheck(null, file);
    }

    /** What Tab would do: replace {@code word} with {@code replacement}, creating {@code create} first if not null. */
    private record TabExpansion(LanguageSupport.Word word, String replacement, Path create) {
    }

    /**
     * Tab shortcuts in a function argument: {@code this} becomes the open function's id, and {@code /name} the id of a
     * sibling function (same folder), which is created if missing.
     */
    private Optional<TabExpansion> tabExpansion(Document document, String text, int caret) {
        Path file = document.file;
        if (file == null || document.language == null) {
            return Optional.empty();
        }
        Optional<LanguageSupport.Word> word = document.language.functionWordAt(text, caret);
        DataPackLayout layout = document.language.dataPackLayout();
        Optional<DataPackLayout.ResourceFile> own = layout.dataPath(file.toString()).flatMap(layout::locate)
                .filter(resource -> !resource.tag() && DataPackLayout.FUNCTION.equals(resource.kind().id()));
        if (word.isEmpty() || own.isEmpty()) {
            return Optional.empty();
        }
        String id = own.get().id();
        String written = word.get().text();
        if (written.equals("this")) {
            return Optional.of(new TabExpansion(word.get(), id, null));
        }
        if (!written.startsWith("/") || written.length() < 2 || written.endsWith("/")) {
            return Optional.empty();
        }
        String folder = ExtractFunction.id(ExtractFunction.folderOf(id), "");
        String name = written.substring(1);
        Path sibling = file.resolveSibling(name + own.get().kind().extension());
        return Optional.of(new TabExpansion(word.get(), folder + name, Files.notExists(sibling) ? sibling : null));
    }

    private boolean expandFunctionWord(Document document, String text, int caret) {
        Optional<TabExpansion> expansion = tabExpansion(document, text, caret);
        if (expansion.isEmpty()) {
            return false;
        }
        TabExpansion tab = expansion.get();
        if (tab.create() != null) {
            try {
                Files.createDirectories(tab.create().getParent());
                Files.createFile(tab.create());
            } catch (IOException | RuntimeException e) {
                messageObserver.accept("Could not create " + tab.create().getFileName() + ": " + e.getMessage());
                return false;
            }
        }
        document.view.showHint(null);
        document.view.replaceRange(tab.word().start(), tab.word().end(), tab.replacement());
        document.view.setCaret(tab.word().start() + tab.replacement().length());
        return true;
    }

    /** Tells the editor what Tab would do at the caret, so it can show it. */
    private void showTabHint(Document document) {
        String text = document.text;
        int caret = offsetOf(text, document.line, document.column);
        EditorView.Hint hint = null;
        if (caret >= 0) {
            hint = tabExpansion(document, text, caret).map(tab -> new EditorView.Hint(tab.word().start(),
                    tab.word().end(), (tab.create() != null ? "Tab: create function " : "Tab: insert ") + tab.replacement(),
                    tab.create() != null)).orElse(null);
        }
        document.view.showHint(hint);
    }

    /**
     * Works out, off the UI thread, where the caret of {@code document} is in its structure and shows it under the
     * editor. Quick caret moves only work out the last one.
     */
    private void updateBreadcrumbs(Document document) {
        LanguageSupport language = document.language;
        if (document.view == null || language == null) {
            return;
        }
        String text = document.text;
        int line = document.line;
        int column = document.column;
        breadcrumbs.submit(() -> {
            int caret = offsetOf(text, line, column);
            List<Breadcrumb> path = caret < 0 ? List.of() : language.breadcrumbs(text, caret);
            ui.execute(() -> document.view.showBreadcrumbs(path));
        });
    }

    private final LanguageSupportProvider languages;
    private final UiExecutor ui;
    private final Debouncer analysis;
    /** Works out the breadcrumbs at the caret. */
    private final Debouncer breadcrumbs;
    /** Opens and saves images; null when images cannot be edited (tests). */
    private final PixelArtFiles pixelArt;
    /** Plays sounds; null when sounds cannot be played (tests). */
    private final SoundOutput soundOutput;
    /** Decodes sounds and reads structures off the UI thread. */
    private final Executor soundDecoding;
    private Supplier<Optional<Path>> projectRoot = Optional::empty;
    /** Where structure previews read block models and textures. */
    private StructurePresenter.Assets structureAssets = () -> AssetSource.NONE;
    private Supplier<Optional<WorldStructures.Setup>> structureWorld =
            Optional::empty;
    /** Files opened read-only (vanilla files read out of the game's jars). */
    private Predicate<Path> readOnlyFiles = file -> false;

    private volatile EditorTabsView view;
    /** The active Minecraft version's language support, without project files. */
    private volatile LanguageSupport baseSupport;
    private volatile Collection<String> dataPackFiles = List.of();
    private volatile Collection<String> assetFiles = List.of();
    private volatile ProjectSymbols symbols = ProjectSymbols.EMPTY;
    /** {@link #baseSupport} with {@link #dataPackFiles}, {@link #assetFiles} and {@link #symbols}. */
    private volatile LanguageSupport projectSupport;
    /** The open documents in tab order. Changed on the UI thread, read by the analysis thread too. */
    private final List<Document> documents = new CopyOnWriteArrayList<>();
    /** The selected tab's document, or null when no tab is open. */
    private volatile Document active;
    private long activations;
    private boolean wordWrap;
    private SidebarWidths sidebars = SidebarWidths.DEFAULT;
    private Consumer<SidebarWidths> sidebarsObserver = widths -> { };
    private CaretObserver caretObserver = (line, column) -> { };
    private IntConsumer problemObserver = count -> { };
    private Consumer<DocumentLink> linkObserver = link -> { };
    private Consumer<String> messageObserver = message -> { };
    private Consumer<Path> newFileObserver = folder -> { };
    private BiConsumer<Path, String> textObserver = (file, text) -> { };
    private Runnable tabsObserver = () -> { };
    private DocumentObserver documentObserver = new DocumentObserver() {
        @Override
        public void documentOpened(Path file, String text) {
        }

        @Override
        public void textChanged(String text) {
        }
    };

    @Autowired
    public EditorPresenter(LanguageSupportProvider languages, UiExecutor ui, PixelArtFiles pixelArt,
                           SoundOutput soundOutput) {
        this(languages, ui, Debouncer.delayed(Duration.ofMillis(250), "editor-analysis"),
                Debouncer.delayed(Duration.ofMillis(80), "editor-breadcrumbs"), pixelArt, soundOutput,
                task -> Thread.ofVirtual().name("sound-decoding").start(task));
    }

    EditorPresenter(LanguageSupportProvider languages, UiExecutor ui, Debouncer analysis) {
        this(languages, ui, analysis, null);
    }

    EditorPresenter(LanguageSupportProvider languages, UiExecutor ui, Debouncer analysis, PixelArtFiles pixelArt) {
        this(languages, ui, analysis, pixelArt, null, Runnable::run);
    }

    EditorPresenter(LanguageSupportProvider languages, UiExecutor ui, Debouncer analysis, PixelArtFiles pixelArt,
                    SoundOutput soundOutput, Executor soundDecoding) {
        this(languages, ui, analysis, analysis, pixelArt, soundOutput, soundDecoding);
    }

    private EditorPresenter(LanguageSupportProvider languages, UiExecutor ui, Debouncer analysis, Debouncer breadcrumbs,
                            PixelArtFiles pixelArt, SoundOutput soundOutput, Executor soundDecoding) {
        this.languages = languages;
        this.ui = ui;
        this.analysis = analysis;
        this.breadcrumbs = breadcrumbs;
        this.pixelArt = pixelArt;
        this.soundOutput = soundOutput;
        this.soundDecoding = soundDecoding;
    }

    /** Tells where the open project is: images keep their layers and palette in its {@code .intellip} folder. */
    public void setProjectRoot(Supplier<Optional<Path>> root) {
        this.projectRoot = root;
    }

    /**
     * Which files open read-only: their editor takes no typing and they are never saved (vanilla files read out of the
     * game's jars). Applies to tabs opened later.
     */
    public void setReadOnlyFiles(Predicate<Path> readOnly) {
        this.readOnlyFiles = readOnly;
    }

    /** Binds the view and opens the sample in its first tab. Must be called on the UI thread. */
    public void attach(EditorTabsView view) {
        this.view = view;
        this.baseSupport = languages.languageSupport();
        this.projectSupport = withProjectFiles(baseSupport);
        view.setListener(this);
        activate(add(0, null, loadSample()));
    }

    /**
     * Shows {@code path} in the editor: selects its tab if it is open, else opens it in a new tab next to the active
     * one (the sample's tab closes). Later saves write back to it. Like JetBrains IDEs, the tab that is left is saved
     * first if it was modified. Must be called on the UI thread.
     *
     * @throws IOException if the file cannot be read or is neither text nor a PNG; the active tab stays active
     */
    public void openFile(Path path) throws IOException {
        Optional<Document> open = find(path);
        if (open.isPresent()) {
            activate(open.get());
            return;
        }
        Document current = active;
        int index = current == null ? documents.size() : documents.indexOf(current) + 1;
        Document opened = PixelArtFiles.isImage(path) ? addImage(index, path)
                : OggVorbis.isSound(path) ? addSound(index, path)
                : isStructure(path) ? addStructure(index, path)
                : add(index, path, readText(path));
        activate(opened);
        documents.stream().filter(document -> document.file == null).toList().forEach(this::remove);
    }

    /** The open files in tab order (the sample is not a file). */
    public List<Path> openFiles() {
        return documents.stream().map(document -> document.file).filter(Objects::nonNull).toList();
    }

    /** The active document's text now; empty when no tab is open or it shows an image. */
    public String text() {
        Document current = active;
        return current == null ? "" : current.text;
    }

    /** The active tab's title (the file name, marked when deleted), or empty when no tab is open. */
    public Optional<String> activeTitle() {
        return Optional.ofNullable(active).map(Document::title);
    }

    /**
     * Replaces the active document's text with {@code newText} from another source (misode), as the smallest edit so
     * the caret, undo history and untouched lines stay. Must be called on the UI thread.
     */
    public void replaceText(String newText) {
        Document current = active;
        if (current == null || current.view == null) {
            return;
        }
        String normalized = newText.replace("\r\n", "\n");
        JsonSync.edit(current.text, normalized)
                .ifPresent(edit -> current.view.replaceRange(edit.start(), edit.end(), edit.replacement()));
    }

    /** The text of {@code file}'s tab now, or empty if no tab has it open as text. */
    public Optional<String> text(Path file) {
        return find(file).filter(document -> document.view != null).map(document -> document.text);
    }

    /**
     * Replaces the text of {@code file}'s tab with {@code newText} from another source (the translation table), as the
     * smallest edit, and saves it, as leaving the tab would. Returns false if no tab has the file open. Must be called on
     * the UI thread.
     */
    public boolean replaceText(Path file, String newText) {
        Optional<Document> open = find(file).filter(document -> document.view != null);
        if (open.isEmpty()) {
            return false;
        }
        Document document = open.get();
        JsonSync.edit(document.text, newText.replace("\r\n", "\n"))
                .ifPresent(edit -> document.view.replaceRange(edit.start(), edit.end(), edit.replacement()));
        saveQuietly(document);
        return true;
    }

    /** Moves the caret to a 1-based line of the active document. Must be called on the UI thread. */
    public void goToLine(int line) {
        Document current = active;
        if (current != null && current.view != null && line > 0) {
            current.view.goToLine(line);
        }
    }

    /** The active document's file, or empty for the sample or when no tab is open. */
    public Optional<Path> currentFile() {
        Document current = active;
        return current == null ? Optional.empty() : Optional.ofNullable(current.file);
    }

    /**
     * Writes the active document to its file, recreating it if it was deleted. Returns the file, or empty if there is
     * nothing to save to (the sample, no tab).
     */
    public Optional<Path> save() throws IOException {
        Document current = active;
        return current == null || current.file == null ? Optional.empty() : Optional.of(save(current));
    }

    private Path save(Document document) throws IOException {
        Path target = document.file;
        if (document.readOnly()) {
            throw new IOException(document.name() + " is read-only");
        }
        if (document.image != null) {
            document.image.save(target);
        } else if (document.sound != null || document.structure != null) {
            return target; // never edited: nothing to write
        } else {
            String content = document.text;
            Files.writeString(target, content, StandardCharsets.UTF_8);
            document.savedText = content;
        }
        if (document.deleted) {
            document.deleted = false;
            document.showTab();
        }
        return target;
    }

    /** Saves every modified tab, as leaving it would. Returns false if one could not be saved. Must be called on the UI thread. */
    public boolean saveAll() {
        boolean saved = true;
        for (Document document : List.copyOf(documents)) {
            if (!document.deleted) {
                saved &= saveQuietly(document);
            }
        }
        return saved;
    }

    /**
     * Reads open files again after something else rewrote them on disk (a git checkout, pull or rollback), as the
     * smallest edit so carets stay. Tabs with unsaved edits keep them; a file that is gone is marked deleted, one that
     * is back is not any more. Must be called on the UI thread.
     */
    public void reloadFromDisk() {
        for (Document document : List.copyOf(documents)) {
            Path file = document.file;
            if (file == null || document.modified()) {
                continue;
            }
            if (!Files.isRegularFile(file)) {
                if (!document.deleted) {
                    fileDeleted(file);
                }
                continue;
            }
            if (document.deleted) {
                document.deleted = false;
                document.showTab();
            }
            if (document.image != null || document.sound != null || document.structure != null) {
                reloadIfChanged(document);
                continue;
            }
            String disk;
            try {
                disk = readText(file);
            } catch (IOException e) {
                messageObserver.accept("Could not reload " + document.title() + ": " + e.getMessage());
                continue;
            }
            if (!disk.equals(document.text)) {
                String old = document.text;
                document.savedText = disk;
                JsonSync.edit(old, disk)
                        .ifPresent(edit -> document.view.replaceRange(edit.start(), edit.end(), edit.replacement()));
            }
        }
    }

    /** Saves {@code document} if modified; reports a failure and returns false. */
    private boolean saveQuietly(Document document) {
        if (!document.modified()) {
            return true;
        }
        try {
            save(document);
            return true;
        } catch (IOException e) {
            messageObserver.accept("Could not save " + document.title() + ": " + e.getMessage());
            return false;
        }
    }

    /**
     * Follows a rename or move of open files, or of a folder above them. Returns whether an open file was affected.
     */
    public boolean fileMoved(Path from, Path to) {
        if (pixelArt != null) {
            pixelArt.moved(projectRoot.get().orElse(null), from, to);
        }
        boolean affected = false;
        for (Document document : documents) {
            Path current = document.file;
            if (current == null || !current.startsWith(from)) {
                continue;
            }
            affected = true;
            if (document.view != null) {
                textObserver.accept(current, null);
            }
            document.file = to.resolve(from.relativize(current).toString());
            if (document.view != null) {
                textObserver.accept(document.file, document.text);
            }
            document.showTab();
            if (document.view != null) {
                // A rename can change the language (tick.txt -> tick.mcfunction) or the kind (moved into loot_table/).
                updateLanguage(document);
                scheduleAnalysis(document);
            }
            if (document == active) {
                documentObserver.documentOpened(document.file, document.text);
            }
        }
        return affected;
    }

    /**
     * Open files, or a folder above them, were deleted. Their text stays in their tabs, but leaving or closing a tab
     * no longer writes it back (an explicit save still does). Returns whether an open file was affected.
     */
    public boolean fileDeleted(Path path) {
        boolean affected = false;
        for (Document document : documents) {
            Path current = document.file;
            if (current == null || !current.startsWith(path)) {
                continue;
            }
            affected = true;
            document.savedText = document.text;
            document.deleted = true;
            document.showTab();
        }
        return affected;
    }

    public void setCaretObserver(CaretObserver observer) {
        this.caretObserver = observer;
    }

    public void setProblemObserver(IntConsumer observer) {
        this.problemObserver = observer;
    }

    /** Receives the links the user activates; the observer opens their target. */
    public void setLinkObserver(Consumer<DocumentLink> observer) {
        this.linkObserver = observer;
    }

    /** Receives problems for the status bar, e.g. that a file could not be saved when its tab was left. */
    public void setMessageObserver(Consumer<String> observer) {
        this.messageObserver = observer;
    }

    /** Called when the user dragged the image editor's side columns to new widths. */
    public void setSidebarsObserver(Consumer<SidebarWidths> observer) {
        this.sidebarsObserver = observer;
    }

    /** Sizes the side columns of every image tab, and of those opened later. */
    public void setSidebars(SidebarWidths widths) {
        sidebars = widths;
        documents.stream().filter(document -> document.image != null)
                .forEach(document -> document.image.setSidebarWidths(widths.palette(), widths.side()));
    }

    /** Called when the open files ({@link #openFiles}) or the active one changed. */
    public void setTabsObserver(Runnable observer) {
        this.tabsObserver = observer;
    }

    /** Follows the active document and its text, e.g. to mirror it in misode. */
    public void setDocumentObserver(DocumentObserver observer) {
        this.documentObserver = observer;
    }

    @Override
    public void onTabSelected(TabView tab) {
        byView(tab).ifPresent(this::activate);
    }

    @Override
    public void onTabCloseRequested(TabView tab) {
        byView(tab).ifPresent(this::close);
    }

    @Override
    public void onCloseOthersRequested(TabView tab) {
        byView(tab).ifPresent(keep -> {
            activate(keep);
            documents.stream().filter(document -> document != keep).toList().forEach(this::close);
        });
    }

    @Override
    public void onCloseAllRequested() {
        List.copyOf(documents).forEach(this::close);
    }

    @Override
    public void onTabMoved(TabView tab, int index) {
        byView(tab).ifPresent(document -> {
            documents.remove(document);
            documents.add(Math.clamp(index, 0, documents.size()), document);
            tabsObserver.run();
        });
    }

    @Override
    public void onNewFileRequested(TabView tab) {
        byView(tab).map(document -> document.file).map(Path::getParent).ifPresent(newFileObserver);
    }

    /**
     * Follows the text of every open file: called with the new text on each edit and when a file opens or moves in, and
     * with null when its tab closes or it moves away (the disk counts again). Called on the UI thread.
     */
    public void setTextObserver(BiConsumer<Path, String> observer) {
        this.textObserver = observer;
    }

    /**
     * The objectives, tags, storages and macro parameters of the open project changed: completion and checks of every tab
     * follow. Must be called on the UI thread.
     */
    public void setSymbols(ProjectSymbols projectSymbols) {
        symbols = projectSymbols;
        LanguageSupport base = baseSupport;
        if (base == null) {
            return;
        }
        projectSupport = withProjectFiles(base);
        updateLanguages();
        documents.stream().filter(document -> document.view != null).forEach(this::scheduleAnalysis);
    }

    /**
     * The active version's language support knowing the project's files and symbols (registries, translation keys), for
     * other presenters; the bundled one before {@link #attach}.
     */
    public LanguageSupport projectLanguage() {
        LanguageSupport project = projectSupport;
        return project != null ? project : languages.languageSupport();
    }

    /**
     * The link at the caret of the active tab ({@link LanguageSupport#linkAt}), for Find Usages; empty when there is none
     * or no text tab is active.
     */
    public Optional<DocumentLink> linkAtCaret() {
        Document current = active;
        if (current == null || current.view == null || current.language == null) {
            return Optional.empty();
        }
        int offset = offsetOf(current.text, current.line, current.column);
        if (offset < 0) {
            return Optional.empty();
        }
        Optional<DocumentLink> link = current.language.linkAt(current.text, offset);
        // The caret right after a name still means that name.
        return link.isPresent() || offset == 0 ? link : current.language.linkAt(current.text, offset - 1);
    }

    /**
     * Selects {@code length} characters from {@code column} (0-based) of {@code line} (0-based) in the active document.
     * Must be called on the UI thread.
     */
    /** The language support of the active text tab; empty when none is active (image, sound, no tab). UI thread. */
    public Optional<LanguageSupport> activeLanguage() {
        Document current = active;
        return current == null || current.view == null ? Optional.empty() : Optional.ofNullable(current.language);
    }

    /**
     * Puts the caret of the active text tab at {@code offset}, its line centered in view; with {@code focus}, the editor
     * takes the keyboard too. UI thread.
     */
    public void moveCaret(int offset, boolean focus) {
        Document current = active;
        if (current == null || current.view == null) {
            return;
        }
        int caret = Math.clamp(offset, 0, current.text.length());
        int line = 1;
        for (int i = current.text.indexOf('\n'); i >= 0 && i < caret; i = current.text.indexOf('\n', i + 1)) {
            line++;
        }
        current.view.goToLine(line);
        if (focus) {
            current.view.select(caret, caret);
        } else {
            current.view.setCaret(caret);
        }
    }

    public void select(int line, int column, int length) {
        Document current = active;
        if (current == null || current.view == null) {
            return;
        }
        int offset = offsetOf(current.text, line + 1, column + 1);
        if (offset < 0) {
            return;
        }
        current.view.goToLine(line + 1);
        current.view.select(offset, Math.min(current.text.length(), offset + length));
    }

    /** The offset of a 1-based line and column in {@code text}, or -1 when there is no such line. */
    private static int offsetOf(String text, int line, int column) {
        int offset = 0;
        for (int i = 1; i < line; i++) {
            int newline = text.indexOf('\n', offset);
            if (newline < 0) {
                return -1;
            }
            offset = newline + 1;
        }
        int lineEnd = text.indexOf('\n', offset);
        return Math.min(offset + Math.max(0, column - 1), lineEnd < 0 ? text.length() : lineEnd);
    }

    /** Receives the folder of the tab on which the user chose New File. */
    public void setNewFileObserver(Consumer<Path> observer) {
        this.newFileObserver = observer;
    }

    /**
     * Saves and closes every tab, the active one last so no other tab gets activated on the way. Tabs that cannot be
     * saved stay open. Returns false if one stayed. Must be called on the UI thread.
     */
    public boolean closeAll() {
        Document current = active;
        for (Document document : List.copyOf(documents)) {
            if (document != current) {
                close(document);
            }
        }
        if (current != null) {
            close(current);
        }
        return documents.isEmpty();
    }

    /** Saves {@code document} if modified and closes its tab; a file that cannot be saved stays open. */
    private void close(Document document) {
        if (!document.deleted && !saveQuietly(document)) {
            return;
        }
        if (document == active) {
            Document next = documents.stream().filter(other -> other != document)
                    .max(Comparator.comparingLong(other -> other.activated)).orElse(null);
            if (next != null) {
                activate(next);
            } else {
                active = null;
                problemObserver.accept(0);
                documentObserver.documentOpened(null, "");
            }
        }
        remove(document);
    }

    private void remove(Document document) {
        if (document.file != null && document.view != null) {
            textObserver.accept(document.file, null);
        }
        documents.remove(document);
        if (document.sound != null) {
            document.sound.dispose();
        }
        if (document.structure != null) {
            document.structure.dispose();
        }
        view.closeTab(document.tab);
        tabsObserver.run();
    }

    /** Opens a tab for {@code text} at {@code index} without selecting it. */
    private Document add(int index, Path file, String text) {
        EditorView editor = view.addTab(index, file == null ? SAMPLE_TITLE : nameOf(file), null);
        Document document = new Document(editor, editor, null, null, file, text);
        document.showTab();
        editor.setListener(document);
        editor.setWordWrap(wordWrap);
        editor.setReadOnly(document.readOnly());
        // The language goes first, so the text is never highlighted as another language.
        updateLanguage(document);
        editor.setText(text);
        documents.add(index, document);
        if (file != null) {
            textObserver.accept(file, text);
        }
        scheduleAnalysis(document);
        return document;
    }

    /** Opens a pixel editor tab for the PNG {@code file} at {@code index} without selecting it. */
    private Document addImage(int index, Path file) throws IOException {
        if (pixelArt == null) {
            throw new IOException("images cannot be edited");
        }
        PixelEditorView editor = view.addImageTab(index, nameOf(file), null);
        PixelEditorPresenter image = new PixelEditorPresenter(editor, pixelArt, new PixelEditorPresenter.Host() {
            @Override
            public Optional<Path> root() {
                return projectRoot.get();
            }

            @Override
            public void showMessage(String message) {
                messageObserver.accept(message);
            }

            @Override
            public void sidebarsResized(int paletteWidth, int sideWidth) {
                setSidebars(new SidebarWidths(paletteWidth, sideWidth));
                sidebarsObserver.accept(sidebars);
            }
        });
        image.setSidebarWidths(sidebars.palette(), sidebars.side());
        image.setReadOnly(readOnlyFiles.test(file));
        try {
            image.open(file);
        } catch (IOException | RuntimeException e) {
            view.closeTab(editor);
            throw e instanceof IOException io ? io : new IOException(e.getMessage(), e);
        }
        Document document = new Document(editor, null, image, null, file, "");
        document.showTab();
        documents.add(index, document);
        return document;
    }

    /** Opens a sound player tab for the {@code .ogg} {@code file} at {@code index} without selecting it. */
    private Document addSound(int index, Path file) throws IOException {
        if (soundOutput == null) {
            throw new IOException("sounds cannot be played");
        }
        SoundView player = view.addSoundTab(index, nameOf(file), null);
        SoundPresenter sound = new SoundPresenter(player, soundOutput, soundDecoding, ui,
                message -> messageObserver.accept(message));
        sound.open(file);
        Document document = new Document(player, null, null, sound, file, "");
        document.showTab();
        documents.add(index, document);
        return document;
    }

    /** Whether {@code file} opens in a structure preview: a binary NBT file ({@code .nbt}). */
    static boolean isStructure(Path file) {
        return NbtIo.isNbt(file);
    }

    /**
     * Where structure previews read block models and textures: the project's resource packs, then the game's client
     * jar. Applies to structures opened later.
     */
    public void setStructureAssets(StructurePresenter.Assets assets) {
        this.structureAssets = assets;
    }

    /**
     * Where the test world's saved structures go, so structure tabs offer Copy from World for the file one copies onto.
     * Asked on the UI thread each time a structure tab opens or shows.
     */
    public void setStructureWorld(
            Supplier<Optional<WorldStructures.Setup>> world) {
        this.structureWorld = world;
    }

    /** Opens a structure preview tab for the {@code .nbt} {@code file} at {@code index} without selecting it. */
    private Document addStructure(int index, Path file) throws IOException {
        if (pixelArt == null) {
            throw new IOException("structures cannot be shown");
        }
        StructureView preview = view.addStructureTab(index, nameOf(file), null);
        StructurePresenter structure = new StructurePresenter(preview, structureAssets, pixelArt.codec(),
                soundDecoding, ui, message -> messageObserver.accept(message));
        structure.setWorldSource(() -> structureWorld.get());
        structure.open(file);
        Document document = new Document(preview, null, null, null, file, "");
        document.structure = structure;
        document.showTab();
        documents.add(index, document);
        return document;
    }

    /** Makes {@code document} the active one, saving the document that is left if it was modified. */
    private void activate(Document document) {
        document.activated = ++activations;
        Document previous = active;
        view.selectTab(document.tab);
        reloadIfChanged(document);
        if (previous == document) {
            return;
        }
        if (previous != null && !previous.deleted) {
            saveQuietly(previous);
        }
        active = document;
        caretObserver.caretMoved(document.line, document.column);
        problemObserver.accept(document.problems);
        documentObserver.documentOpened(document.file, document.text);
        tabsObserver.run();
    }

    private Optional<Document> find(Path file) {
        return documents.stream().filter(document -> file.equals(document.file)).findFirst();
    }

    private Optional<Document> byView(TabView tab) {
        return documents.stream().filter(document -> document.tab == tab).findFirst();
    }

    /**
     * An image changed on disk (painted in Blockbench, say) is read again when its tab shows and it has no edits; so is a
     * sound.
     */
    private void reloadIfChanged(Document document) {
        if (document.file == null || document.deleted) {
            return;
        }
        if (document.sound != null) {
            document.sound.reloadIfChanged(document.file);
            return;
        }
        if (document.structure != null) {
            document.structure.reloadIfChanged(document.file);
            return;
        }
        if (document.image == null) {
            return;
        }
        try {
            document.image.reloadIfChanged(document.file);
        } catch (IOException | RuntimeException e) {
            messageObserver.accept("Could not reload " + document.title() + ": " + e.getMessage());
        }
    }

    private static String nameOf(Path file) {
        Path name = file.getFileName();
        return name == null ? file.toString() : name.toString();
    }

    /** Re-selects the language for {@code document}'s file and hands it to its editor. */
    private void updateLanguage(Document document) {
        LanguageSupport project = projectSupport;
        if (project == null || document.view == null) {
            return;
        }
        Path file = document.file;
        document.language = project.forFile(file == null ? null : file.toString());
        document.view.setLanguageSupport(document.language);
        updateBreadcrumbs(document);
    }

    private void updateLanguages() {
        documents.forEach(this::updateLanguage);
    }

    /**
     * The files of the open project's data packs changed (paths relative to {@code data/}, see
     * {@code DataPackScanner.Result#files}). Must be called on the UI thread.
     */
    public void setDataPackFiles(Collection<String> files) {
        dataPackFiles = List.copyOf(files);
        LanguageSupport base = baseSupport;
        if (base == null) {
            return;
        }
        projectSupport = withProjectFiles(base);
        updateLanguages();
    }

    /** Wraps long lines in every tab, and in the tabs opened later, or stops wrapping them. */
    public void setWordWrap(boolean wordWrap) {
        this.wordWrap = wordWrap;
        documents.stream().filter(document -> document.view != null)
                .forEach(document -> document.view.setWordWrap(wordWrap));
    }

    /**
     * The files of the open project's resource packs changed (paths relative to {@code assets/}, see
     * {@code DataPackScanner.Result#assetFiles}). Must be called on the UI thread.
     */
    public void setResourcePackFiles(Collection<String> files) {
        assetFiles = List.copyOf(files);
        LanguageSupport base = baseSupport;
        if (base == null) {
            return;
        }
        projectSupport = withProjectFiles(base);
        updateLanguages();
    }

    private LanguageSupport withProjectFiles(LanguageSupport base) {
        return base.withDataPackFiles(dataPackFiles).withResourcePackFiles(assetFiles).withSymbols(symbols);
    }

    @EventListener
    public void onMinecraftDataChanged(MinecraftDataChangedEvent event) {
        baseSupport = event.languageSupport();
        if (view == null) {
            return;
        }
        ui.execute(() -> {
            projectSupport = withProjectFiles(baseSupport);
            updateLanguages();
            documents.stream().filter(document -> document.view != null).forEach(this::scheduleAnalysis);
        });
    }

    /** Another version's jars: structure previews read their block models and textures again. */
    @EventListener
    public void onVanillaFilesChanged(VanillaFilesChangedEvent event) {
        if (view == null) {
            return;
        }
        ui.execute(() -> documents.stream()
                .filter(document -> document.structure != null && document.file != null && !document.deleted)
                .forEach(document -> document.structure.open(document.file)));
    }

    /**
     * Marks {@code document} for analysis. One debounced job analyzes every marked document, so a quick switch to
     * another tab never drops the analysis of the one that was edited.
     */
    private void scheduleAnalysis(Document document) {
        document.stale = true;
        document.changesStale = true;
        submitAnalysis();
    }

    /** Runs the analysis job: diagnostics of stale documents, changed lines of those whose text or base text changed. */
    private void submitAnalysis() {
        analysis.submit(() -> {
            for (Document stale : documents) {
                if (stale.view == null) {
                    continue;
                }
                if (stale.changesStale) {
                    stale.changesStale = false;
                    String base = stale.baseText;
                    List<LineChange> changes = base == null ? List.of() : LineDiff.diff(base, stale.text);
                    ui.execute(() -> stale.view.showLineChanges(changes));
                }
                if (!stale.stale) {
                    continue;
                }
                stale.stale = false;
                List<Diagnostic> diagnostics = stale.language.diagnose(stale.text);
                // Weak warnings are hints, not problems.
                int problems = (int) diagnostics.stream()
                        .filter(diagnostic -> diagnostic.severity() != Diagnostic.Severity.WEAK_WARNING).count();
                ui.execute(() -> {
                    stale.view.showDiagnostics(diagnostics);
                    stale.problems = problems;
                    if (stale == active) {
                        problemObserver.accept(problems);
                    }
                });
            }
        });
    }

    /**
     * The text {@code file} has in the last commit (null: none), which its editor marks changed lines against: added,
     * modified and deleted lines in the gutter, like JetBrains IDEs. UI thread.
     */
    public void setBaseText(Path file, String base) {
        for (Document document : documents) {
            if (document.view != null && file.equals(document.file) && !Objects.equals(base, document.baseText)) {
                document.baseText = base;
                document.changesStale = true;
                submitAnalysis();
            }
        }
    }

    private static String readText(Path path) throws IOException {
        if (Files.size(path) > MAX_FILE_BYTES) {
            throw new IOException("the file is larger than " + MAX_FILE_BYTES / (1024 * 1024) + " MB");
        }
        byte[] bytes = Files.readAllBytes(path);
        for (int i = 0; i < Math.min(bytes.length, 8000); i++) {
            if (bytes[i] == 0) {
                throw new IOException("it is a binary file");
            }
        }
        return new String(bytes, StandardCharsets.UTF_8).replace("\r\n", "\n");
    }

    private static String loadSample() {
        try (InputStream in = EditorPresenter.class.getResourceAsStream(SAMPLE)) {
            return in == null ? "" : new String(in.readAllBytes(), StandardCharsets.UTF_8).replace("\r\n", "\n");
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
