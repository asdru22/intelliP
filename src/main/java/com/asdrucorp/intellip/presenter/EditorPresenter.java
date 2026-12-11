package com.asdrucorp.intellip.presenter;

import com.asdrucorp.intellip.git.LineChange;
import com.asdrucorp.intellip.git.LineDiff;
import com.asdrucorp.intellip.language.DataPackLayout;
import com.asdrucorp.intellip.language.Diagnostic;
import com.asdrucorp.intellip.language.DocumentLink;
import com.asdrucorp.intellip.language.LanguageSupport;
import com.asdrucorp.intellip.language.Languages;
import com.asdrucorp.intellip.language.LanguagesProvider;
import com.asdrucorp.intellip.language.symbol.ProjectSymbols;
import com.asdrucorp.intellip.minecraft.MinecraftDataChangedEvent;
import com.asdrucorp.intellip.misode.JsonSync;
import com.asdrucorp.intellip.project.Workspace;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Supplier;
import java.util.stream.Stream;

/**
 * Drives the {@link EditorTabsView}: one tab, with its own {@link EditorView}, per open document. Each document gets
 * the active language support, is re-analyzed off the UI thread after edits, and gets its diagnostics pushed back.
 * The language support handed to an editor is the active Minecraft version's, extended with the open project's data
 * pack files ({@link #setDataPackFiles}) so completion suggests the project's own functions, advancements, loot tables
 * and tags, and chosen for the document's file ({@link Languages#forFile}): functions, JSON that knows which kind
 * of data pack file it is, or plain text.
 *
 * <p>Files that are not text open in a tab of their {@link TabKind} (PNG images, {@code .ogg} sounds, {@code .nbt}
 * structures): the first kind that accepts a file opens it. Those tabs have no text: the text methods answer for them
 * as if no text were open. The editor actions of text tabs live in their own classes ({@link ReformatAction},
 * {@link ExtractFunctionAction}, {@link FunctionWordExpander}, {@link BreadcrumbsUpdater}); what other presenters follow
 * goes out as {@link EditorEvent}s.
 *
 * <p>The public methods act on the <em>active</em> document, the selected tab's ({@link #text}, {@link #save},
 * {@link #goToLine} …). Like JetBrains IDEs, a modified file is saved when its tab is left or closed. The bundled sample
 * shows in a tab of its own until the first file is opened.
 */
@Component
public class EditorPresenter implements EditorTabsView.Listener, ActiveDocument, OpenDocuments {

    private static final String SAMPLE = "/samples/example.mcfunction";
    private static final String SAMPLE_TITLE = "example.mcfunction";
    /** Larger files are not opened: the editor re-analyzes the whole text on every edit. */
    private static final long MAX_FILE_BYTES = 4L * 1024 * 1024;

    /**
     * One open tab. A {@link TextDocument} is edited as text here; a {@link KindDocument} is a tab of a
     * {@link TabKind}, which does the rest. Fields read by the analysis thread are volatile.
     */
    private abstract sealed class Document permits TextDocument, KindDocument {
        final TabView tab;
        /** The file, or null for the sample. */
        volatile Path file;
        /** The file was deleted: the content stays, but leaving the tab no longer writes it back. */
        boolean deleted;
        /** When it was last activated, to pick the tab to show when the active one closes. */
        long activated;

        Document(TabView tab, Path file) {
            this.tab = tab;
            this.file = file;
        }

        /** The text shown, for the presenters that follow the active document; empty for tabs without text. */
        public String text() {
            return "";
        }

        /** The caret's 1-based line and column, and the problem count, the status bar shows while the tab is active. */
        public int line() {
            return 1;
        }

        public int column() {
            return 1;
        }

        int problems() {
            return 0;
        }

        /** Whether the content differs from the file. */
        abstract boolean edited();

        /** Writes the content to {@code target}; returns false for content that is never edited, which writes nothing. */
        abstract boolean write(Path target) throws IOException;

        /** Reads the file again if it changed on disk and the tab has no edits. */
        void reloadIfChanged(Path current) throws IOException {
        }

        /** Reads the file again after something else rewrote it (a git checkout); the tab has no edits. */
        void reloadFromDisk(Path current) throws IOException {
            reloadIfChanged(current);
        }

        /** The file was renamed, moved or deleted, or is back. */
        void fileChanged() {
        }

        /** The tab closed: stops what it still runs (playing, loading). */
        void dispose() {
        }

        /** A file the user may look at but not change (a vanilla file): never saved. */
        public boolean readOnly() {
            Path current = file;
            return current != null && readOnlyFiles.test(current);
        }

        boolean modified() {
            return file != null && !readOnly() && edited();
        }

        String name() {
            return file == null ? SAMPLE_TITLE : TabKind.nameOf(file);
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
    }

    /** A tab whose text is edited in a code editor, with the language of its file. */
    private final class TextDocument extends Document implements EditorView.Listener, TextTab {
        final EditorView view;
        volatile String text;
        /** The text as it is on disk; the document is modified while {@link #text} differs from it. */
        String savedText;
        volatile LanguageSupport language;
        /** Where data packs of the language's version keep each kind of resource. */
        volatile DataPackLayout layout = DataPackLayout.DEFAULT;
        /** Needs (re-)analysis. */
        volatile boolean stale;
        /** The text of the last commit its changed lines are marked against, or null for no marks. */
        volatile String baseText;
        /** Its changed lines need working out again. */
        volatile boolean changesStale;
        int problems;
        int line = 1;
        int column = 1;

        TextDocument(EditorView view, Path file, String text) {
            super(view, file);
            this.view = view;
            this.text = text;
            this.savedText = text;
        }

        @Override
        public Path file() {
            return file;
        }

        @Override
        public String text() {
            return text;
        }

        @Override
        public LanguageSupport language() {
            return language;
        }

        @Override
        public DataPackLayout layout() {
            return layout;
        }

        @Override
        public int line() {
            return line;
        }

        @Override
        public int column() {
            return column;
        }

        @Override
        public EditorView view() {
            return view;
        }

        @Override
        public boolean readOnly() {
            return super.readOnly();
        }

        @Override
        int problems() {
            return problems;
        }

        @Override
        boolean edited() {
            return !text.equals(savedText);
        }

        @Override
        boolean write(Path target) throws IOException {
            String content = text;
            Files.writeString(target, content, StandardCharsets.UTF_8);
            savedText = content;
            return true;
        }

        @Override
        void reloadFromDisk(Path current) throws IOException {
            String disk = readText(current);
            if (!disk.equals(text)) {
                String old = text;
                savedText = disk;
                JsonSync.edit(old, disk).ifPresent(edit -> view.replaceRange(edit.start(), edit.end(), edit.replacement()));
            }
        }

        /** Replaces the text with {@code newText} as the smallest edit, so the caret, undo history and untouched lines stay. */
        void replaceText(String newText) {
            JsonSync.edit(text, newText.replace("\r\n", "\n"))
                    .ifPresent(edit -> view.replaceRange(edit.start(), edit.end(), edit.replacement()));
        }

        @Override
        public void onTextChanged(String newText) {
            text = newText;
            if (file != null) {
                events.publish(new EditorEvent.TextChanged(file, newText));
            }
            scheduleAnalysis(this);
            if (this == active) {
                documentObservers.forEach(observer -> observer.textChanged(newText));
            }
        }

        @Override
        public void onCaretMoved(int newLine, int newColumn) {
            line = newLine;
            column = newColumn;
            functionWords.showHint(this);
            breadcrumbs.update(this);
            if (this == active) {
                events.publish(new EditorEvent.CaretMoved(newLine, newColumn));
            }
        }

        @Override
        public void onLinkActivated(DocumentLink link) {
            events.publish(new EditorEvent.LinkActivated(link));
        }

        @Override
        public boolean onTabPressed(String newText, int caret) {
            return functionWords.expand(this, newText, caret);
        }

        @Override
        public boolean canExtractFunction() {
            return extractFunction.canRun(this);
        }

        @Override
        public void onExtractFunction(int selectionStart, int selectionEnd) {
            extractFunction.run(this, selectionStart, selectionEnd);
        }

        @Override
        public boolean canReformat() {
            return reformat.canRun(this);
        }

        @Override
        public void onReformat() {
            reformat.run(this);
        }
    }

    /** A tab of a {@link TabKind}: an image, a sound, a structure … */
    private final class KindDocument extends Document {
        final OpenedTab opened;

        KindDocument(OpenedTab opened, Path file) {
            super(opened.view(), file);
            this.opened = opened;
        }

        @Override
        boolean edited() {
            return opened.edited();
        }

        @Override
        boolean write(Path target) throws IOException {
            return opened.write(target);
        }

        @Override
        void reloadIfChanged(Path current) throws IOException {
            opened.reloadIfChanged(current);
        }

        @Override
        void reloadFromDisk(Path current) throws IOException {
            opened.reloadFromDisk(current);
        }

        @Override
        void fileChanged() {
            opened.fileChanged(file, deleted);
        }

        @Override
        void dispose() {
            opened.dispose();
        }
    }

    private final LanguagesProvider languages;
    private final UiExecutor ui;
    private final Debouncer analysis;
    /** The status bar: problems such as a file that could not be saved when its tab was left. */
    private final StatusSink status;
    /** Files opened read-only (vanilla files read out of the game's jars). */
    private final ReadOnlyFiles readOnlyFiles;
    private final EditorEvents events;
    /** The kinds of tab other than text, the first that accepts a file opens it. */
    private final List<TabKind> kinds;
    private final ReformatAction reformat;
    private final ExtractFunctionAction extractFunction;
    private final FunctionWordExpander functionWords;
    private final BreadcrumbsUpdater breadcrumbs;

    private volatile EditorTabsView view;
    /** The active Minecraft version's languages, without project files. */
    private volatile Languages baseSupport;
    private volatile Collection<String> dataPackFiles = List.of();
    private volatile Collection<String> assetFiles = List.of();
    private volatile ProjectSymbols symbols = ProjectSymbols.EMPTY;
    /** {@link #baseSupport} with {@link #dataPackFiles}, {@link #assetFiles} and {@link #symbols}. */
    private volatile Languages projectSupport;
    /** The open documents in tab order. Changed on the UI thread, read by the analysis thread too. */
    private final List<Document> documents = new CopyOnWriteArrayList<>();
    /** The selected tab's document, or null when no tab is open. */
    private volatile Document active;
    private long activations;
    private boolean wordWrap;
    /** Follow the active document and its text. */
    private final List<DocumentObserver> documentObservers = new CopyOnWriteArrayList<>();

    @Autowired
    public EditorPresenter(LanguagesProvider languages, UiExecutor ui, StatusSink status, Workspace workspace,
                           ReadOnlyFiles readOnlyFiles, EditorEvents events, List<TabKind> kinds) {
        this(languages, ui, Debouncer.delayed(Duration.ofMillis(250), "editor-analysis"),
                Debouncer.delayed(Duration.ofMillis(80), "editor-breadcrumbs"), status, workspace::root,
                readOnlyFiles, events, kinds);
    }

    /**
     * @param analysis    runs the analysis of edited tabs
     * @param breadcrumbs works out the breadcrumbs at the caret
     * @param root        the open project's folder
     */
    EditorPresenter(LanguagesProvider languages, UiExecutor ui, Debouncer analysis, Debouncer breadcrumbs,
                    StatusSink status, Supplier<Optional<Path>> root, ReadOnlyFiles readOnlyFiles, EditorEvents events,
                    List<TabKind> kinds) {
        this.languages = languages;
        this.ui = ui;
        this.analysis = analysis;
        this.status = status;
        this.readOnlyFiles = readOnlyFiles;
        this.events = events;
        this.kinds = List.copyOf(kinds);
        this.reformat = new ReformatAction(status);
        this.extractFunction = new ExtractFunctionAction(status, root);
        this.functionWords = new FunctionWordExpander(status);
        this.breadcrumbs = new BreadcrumbsUpdater(breadcrumbs, ui);
    }

    /** Binds the view and opens the sample in its first tab. Must be called on the UI thread. */
    public void attach(EditorTabsView view) {
        this.view = view;
        this.baseSupport = languages.languages();
        this.projectSupport = withProjectFiles(baseSupport);
        view.setListener(this);
        activate(add(0, null, loadSample()));
    }

    /**
     * Shows {@code path} in the editor: selects its tab if it is open, else opens it in a new tab next to the active
     * one (the sample's tab closes), in a tab of the first {@link TabKind} that accepts it, else as text. Later saves
     * write back to it. Like JetBrains IDEs, the tab that is left is saved first if it was modified. Must be called on
     * the UI thread.
     *
     * @throws IOException if the file cannot be read or shown; the active tab stays active
     */
    public void openFile(Path path) throws IOException {
        Optional<Document> open = find(path);
        if (open.isPresent()) {
            activate(open.get());
            return;
        }
        Document current = active;
        int index = current == null ? documents.size() : documents.indexOf(current) + 1;
        Optional<TabKind> kind = kinds.stream().filter(candidate -> candidate.accepts(path)).findFirst();
        Document opened;
        if (kind.isPresent()) {
            OpenedTab tab = kind.get().open(view, index, path, readOnlyFiles.test(path));
            opened = new KindDocument(tab, path);
            opened.showTab();
            documents.add(index, opened);
        } else {
            opened = add(index, path, readText(path));
        }
        activate(opened);
        documents.stream().filter(document -> document.file == null).toList().forEach(this::remove);
    }

    /** The open files in tab order (the sample is not a file). */
    public List<Path> openFiles() {
        return documents.stream().map(document -> document.file).filter(Objects::nonNull).toList();
    }

    /** The active document's text now; empty when no tab is open or it shows no text. */
    @Override
    public String text() {
        Document current = active;
        return current == null ? "" : current.text();
    }

    /** The active tab's title (the file name, marked when deleted), or empty when no tab is open. */
    public Optional<String> activeTitle() {
        return Optional.ofNullable(active).map(Document::title);
    }

    /**
     * Replaces the active document's text with {@code newText} from another source (misode), as the smallest edit so
     * the caret, undo history and untouched lines stay. Must be called on the UI thread.
     */
    @Override
    public void replaceText(String newText) {
        activeText().ifPresent(current -> current.replaceText(newText));
    }

    /** The text of {@code file}'s tab now, or empty if no tab has it open as text. */
    @Override
    public Optional<String> text(Path file) {
        return findText(file).map(document -> document.text);
    }

    /**
     * Replaces the text of {@code file}'s tab with {@code newText} from another source (the translation table), as the
     * smallest edit, and saves it, as leaving the tab would. Returns false if no tab has the file open. Must be called on
     * the UI thread.
     */
    @Override
    public boolean replaceText(Path file, String newText) {
        Optional<TextDocument> open = findText(file);
        if (open.isEmpty()) {
            return false;
        }
        open.get().replaceText(newText);
        saveQuietly(open.get());
        return true;
    }

    /** Moves the caret to a 1-based line of the active document. Must be called on the UI thread. */
    public void goToLine(int line) {
        if (line > 0) {
            activeText().ifPresent(current -> current.view.goToLine(line));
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
        if (!document.write(target)) {
            return target; // never edited: nothing to write
        }
        if (document.deleted) {
            document.deleted = false;
            document.fileChanged();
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
                document.fileChanged();
                document.showTab();
            }
            try {
                document.reloadFromDisk(file);
            } catch (IOException | RuntimeException e) {
                status.show("Could not reload " + document.title() + ": " + e.getMessage());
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
            status.show("Could not save " + document.title() + ": " + e.getMessage());
            return false;
        }
    }

    /**
     * Follows a rename or move of open files, or of a folder above them. Returns whether an open file was affected.
     */
    public boolean fileMoved(Path from, Path to) {
        kinds.forEach(kind -> kind.fileMoved(from, to));
        boolean affected = false;
        for (Document document : documents) {
            Path current = document.file;
            if (current == null || !current.startsWith(from)) {
                continue;
            }
            affected = true;
            document.file = to.resolve(from.relativize(current).toString());
            document.fileChanged();
            document.showTab();
            if (document instanceof TextDocument text) {
                events.publish(new EditorEvent.TextChanged(current, null));
                events.publish(new EditorEvent.TextChanged(text.file, text.text));
                // A rename can change the language (tick.txt -> tick.mcfunction) or the kind (moved into loot_table/).
                updateLanguage(text);
                scheduleAnalysis(text);
            }
            if (document == active) {
                notifyOpened(document.file, document.text());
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
            if (document instanceof TextDocument text) {
                text.savedText = text.text;
            }
            document.deleted = true;
            document.fileChanged();
            document.showTab();
        }
        return affected;
    }

    /** Adds one more follower of the active document and its text, e.g. misode; they are told in the order added. */
    public void addDocumentObserver(DocumentObserver observer) {
        documentObservers.add(observer);
    }

    private void notifyOpened(Path file, String text) {
        documentObservers.forEach(observer -> observer.documentOpened(file, text));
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
            events.publish(new EditorEvent.OpenFilesChanged());
        });
    }

    @Override
    public void onNewFileRequested(TabView tab) {
        byView(tab).map(document -> document.file).map(Path::getParent)
                .ifPresent(folder -> events.publish(new EditorEvent.NewFileRequested(folder)));
    }

    /**
     * The objectives, tags, storages and macro parameters of the open project changed: completion and checks of every tab
     * follow. Must be called on the UI thread.
     */
    public void setSymbols(ProjectSymbols projectSymbols) {
        symbols = projectSymbols;
        Languages base = baseSupport;
        if (base == null) {
            return;
        }
        projectSupport = withProjectFiles(base);
        updateLanguages();
        textDocuments().forEach(this::scheduleAnalysis);
    }

    /**
     * The active version's languages knowing the project's files and symbols (registries, translation keys), for other
     * presenters; the bundled ones before {@link #attach}.
     */
    public Languages projectLanguages() {
        Languages project = projectSupport;
        return project != null ? project : languages.languages();
    }

    /**
     * The link at the caret of the active tab ({@link LanguageSupport#linkAt}), for Find Usages; empty when there is none
     * or no text tab is active.
     */
    public Optional<DocumentLink> linkAtCaret() {
        TextDocument current = activeText().orElse(null);
        if (current == null || current.language == null) {
            return Optional.empty();
        }
        int offset = current.caretOffset();
        if (offset < 0) {
            return Optional.empty();
        }
        Optional<DocumentLink> link = current.language.linkAt(current.text, offset);
        // The caret right after a name still means that name.
        return link.isPresent() || offset == 0 ? link : current.language.linkAt(current.text, offset - 1);
    }

    /** The language support of the active text tab; empty when none is active (image, sound, no tab). UI thread. */
    public Optional<LanguageSupport> activeLanguage() {
        return activeText().map(current -> current.language);
    }

    /**
     * Puts the caret of the active text tab at {@code offset}, its line centered in view; with {@code focus}, the editor
     * takes the keyboard too. UI thread.
     */
    public void moveCaret(int offset, boolean focus) {
        TextDocument current = activeText().orElse(null);
        if (current == null) {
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

    /**
     * Selects {@code length} characters from {@code column} (0-based) of {@code line} (0-based) in the active document.
     * Must be called on the UI thread.
     */
    public void select(int line, int column, int length) {
        TextDocument current = activeText().orElse(null);
        if (current == null) {
            return;
        }
        int offset = TextTab.offsetOf(current.text, line + 1, column + 1);
        if (offset < 0) {
            return;
        }
        current.view.goToLine(line + 1);
        current.view.select(offset, Math.min(current.text.length(), offset + length));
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
                events.publish(new EditorEvent.ProblemsCounted(0));
                notifyOpened(null, "");
            }
        }
        remove(document);
    }

    private void remove(Document document) {
        if (document.file != null && document instanceof TextDocument) {
            events.publish(new EditorEvent.TextChanged(document.file, null));
        }
        documents.remove(document);
        document.dispose();
        view.closeTab(document.tab);
        events.publish(new EditorEvent.OpenFilesChanged());
    }

    /** Opens a tab for {@code text} at {@code index} without selecting it. */
    private TextDocument add(int index, Path file, String text) {
        EditorView editor = view.addTab(index, file == null ? SAMPLE_TITLE : TabKind.nameOf(file), null,
                EditorView.class);
        TextDocument document = new TextDocument(editor, file, text);
        document.showTab();
        editor.setListener(document);
        editor.setWordWrap(wordWrap);
        editor.setReadOnly(document.readOnly());
        // The language goes first, so the text is never highlighted as another language.
        updateLanguage(document);
        editor.setText(text);
        documents.add(index, document);
        if (file != null) {
            events.publish(new EditorEvent.TextChanged(file, text));
        }
        scheduleAnalysis(document);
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
        events.publish(new EditorEvent.CaretMoved(document.line(), document.column()));
        events.publish(new EditorEvent.ProblemsCounted(document.problems()));
        notifyOpened(document.file, document.text());
        events.publish(new EditorEvent.OpenFilesChanged());
    }

    private Optional<Document> find(Path file) {
        return documents.stream().filter(document -> file.equals(document.file)).findFirst();
    }

    /** {@code file}'s tab when it shows text. */
    private Optional<TextDocument> findText(Path file) {
        return find(file).filter(TextDocument.class::isInstance).map(TextDocument.class::cast);
    }

    /** The active tab when it shows text. */
    private Optional<TextDocument> activeText() {
        return active instanceof TextDocument text ? Optional.of(text) : Optional.empty();
    }

    /** The tabs that show text, in tab order. */
    private Stream<TextDocument> textDocuments() {
        return documents.stream().filter(TextDocument.class::isInstance).map(TextDocument.class::cast);
    }

    private Optional<Document> byView(TabView tab) {
        return documents.stream().filter(document -> document.tab == tab).findFirst();
    }

    /**
     * An image changed on disk (painted in Blockbench, say) is read again when its tab shows and it has no edits; so is a
     * sound.
     */
    private void reloadIfChanged(Document document) {
        Path file = document.file;
        if (file == null || document.deleted) {
            return;
        }
        try {
            document.reloadIfChanged(file);
        } catch (IOException | RuntimeException e) {
            status.show("Could not reload " + document.title() + ": " + e.getMessage());
        }
    }

    /** Re-selects the language for {@code document}'s file and hands it to its editor. */
    private void updateLanguage(TextDocument document) {
        Languages project = projectSupport;
        if (project == null) {
            return;
        }
        Path file = document.file;
        document.language = project.forFile(file == null ? null : file.toString());
        document.layout = project.game().dataPackLayout();
        document.view.setLanguageSupport(document.language);
        breadcrumbs.update(document);
    }

    private void updateLanguages() {
        textDocuments().forEach(this::updateLanguage);
    }

    /**
     * The files of the open project's data packs changed (paths relative to {@code data/}, see
     * {@code DataPackScanner.Result#files}). Must be called on the UI thread.
     */
    public void setDataPackFiles(Collection<String> files) {
        dataPackFiles = List.copyOf(files);
        Languages base = baseSupport;
        if (base == null) {
            return;
        }
        projectSupport = withProjectFiles(base);
        updateLanguages();
        // a function created or deleted changes which calls are errors
        textDocuments().forEach(this::scheduleAnalysis);
    }

    /** Wraps long lines in every tab, and in the tabs opened later, or stops wrapping them. */
    public void setWordWrap(boolean wordWrap) {
        this.wordWrap = wordWrap;
        textDocuments().forEach(document -> document.view.setWordWrap(wordWrap));
    }

    /**
     * The files of the open project's resource packs changed (paths relative to {@code assets/}, see
     * {@code DataPackScanner.Result#assetFiles}). Must be called on the UI thread.
     */
    public void setResourcePackFiles(Collection<String> files) {
        assetFiles = List.copyOf(files);
        Languages base = baseSupport;
        if (base == null) {
            return;
        }
        projectSupport = withProjectFiles(base);
        updateLanguages();
    }

    private Languages withProjectFiles(Languages base) {
        return base.withDataPackFiles(dataPackFiles).withResourcePackFiles(assetFiles).withSymbols(symbols);
    }

    @EventListener
    public void onMinecraftDataChanged(MinecraftDataChangedEvent event) {
        baseSupport = event.languages();
        if (view == null) {
            return;
        }
        ui.execute(() -> {
            projectSupport = withProjectFiles(baseSupport);
            updateLanguages();
            textDocuments().forEach(this::scheduleAnalysis);
        });
    }

    /**
     * Marks {@code document} for analysis. One debounced job analyzes every marked document, so a quick switch to
     * another tab never drops the analysis of the one that was edited.
     */
    private void scheduleAnalysis(TextDocument document) {
        document.stale = true;
        document.changesStale = true;
        submitAnalysis();
    }

    /** Runs the analysis job: diagnostics of stale documents, changed lines of those whose text or base text changed. */
    private void submitAnalysis() {
        analysis.submit(() -> {
            textDocuments().forEach(stale -> {
                if (stale.changesStale) {
                    stale.changesStale = false;
                    String base = stale.baseText;
                    List<LineChange> changes = base == null ? List.of() : LineDiff.diff(base, stale.text);
                    ui.execute(() -> stale.view.showLineChanges(changes));
                }
                if (!stale.stale) {
                    return;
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
                        events.publish(new EditorEvent.ProblemsCounted(problems));
                    }
                });
            });
        });
    }

    /**
     * The text {@code file} has in the last commit (null: none), which its editor marks changed lines against: added,
     * modified and deleted lines in the gutter, like JetBrains IDEs. UI thread.
     */
    public void setBaseText(Path file, String base) {
        findText(file).filter(document -> !Objects.equals(base, document.baseText)).ifPresent(document -> {
            document.baseText = base;
            document.changesStale = true;
            submitAnalysis();
        });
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
