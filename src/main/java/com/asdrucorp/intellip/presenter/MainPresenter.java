package com.asdrucorp.intellip.presenter;

import com.asdrucorp.intellip.IntelliPProperties;
import com.asdrucorp.intellip.git.GitStatus;
import com.asdrucorp.intellip.language.DocumentLink;
import com.asdrucorp.intellip.language.LanguageSupport;
import com.asdrucorp.intellip.language.LanguagesProvider;
import com.asdrucorp.intellip.language.symbol.ProjectSymbols;
import com.asdrucorp.intellip.language.symbol.SymbolIndex;
import com.asdrucorp.intellip.language.symbol.SymbolKey;
import com.asdrucorp.intellip.minecraft.MinecraftDataChangedEvent;
import com.asdrucorp.intellip.minecraft.MinecraftDataStatusEvent;
import com.asdrucorp.intellip.project.CreatedProject;
import com.asdrucorp.intellip.project.ItemBoilerplate;
import com.asdrucorp.intellip.project.MinecraftWorlds;
import com.asdrucorp.intellip.project.RecentFolders;
import com.asdrucorp.intellip.project.Workspace;
import com.asdrucorp.intellip.settings.Keymap;
import com.asdrucorp.intellip.settings.SidebarWidths;
import com.asdrucorp.intellip.structure.AssetSource;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Drives the main window and wires the editor and project tree presenters into it. On startup it reopens the folder
 * that was open last and the editor tabs that were open in it ({@code intellip.projects.reopen-last}); opening a folder
 * later reopens its tabs too.
 */
@Component
public class MainPresenter implements MainView.Listener, ProjectTreePresenter.Host {

    private final EditorPresenter editorPresenter;
    private final NewProjectPresenter newProjectPresenter;
    private final ProjectTreePresenter projectTreePresenter;
    /** The open project: opening one goes through it, and it tells everyone that follows the project. */
    private final Workspace workspace;
    private final EditorNavigator navigator;
    private final ConsolePresenter consolePresenter;
    private final GitPresenter gitPresenter;
    private final MisodePresenter misodePresenter;
    private final BlockbenchPresenter blockbenchPresenter;
    private final TranslationPresenter translationPresenter;
    private final SoundsPresenter soundsPresenter;
    /** The Minecraft game directory, whose launcher assets hold the game's sounds. */
    private final MinecraftWorlds worlds;
    private final SettingsPresenter settingsPresenter;
    private final ProjectSettingsPresenter projectSettingsPresenter;
    private final SearchPresenter searchPresenter;
    private final DataPackIndexer dataPackIndexer;
    private final SymbolIndexer symbolIndexer;
    private final VanillaPresenter vanillaPresenter;
    private final OutlinePresenter outlinePresenter;
    private final UpdatePresenter updatePresenter;
    private final NewItemPresenter newItemPresenter;
    private final StructureCopyPresenter structureCopyPresenter;
    /** The Minecraft cache: files below it (vanilla files read out of the jars) open read-only. */
    private final Path minecraftCache;
    private final RecentFolders recentFolders;
    private final LanguagesProvider languages;
    private final UiExecutor ui;
    /** The status bar line presenters report to; bound to the view on {@link #attach}. */
    private final StatusLine statusLine;
    private final AppLifecycle lifecycle;
    private final Path projectsLocation;
    private final boolean reopenLast;

    private volatile MainView view;
    /** Reopening a folder's tabs: their files are remembered once, at the end. */
    private boolean restoring;

    public MainPresenter(EditorPresenter editorPresenter, NewProjectPresenter newProjectPresenter,
                         ProjectTreePresenter projectTreePresenter, Workspace workspace, EditorNavigator navigator,
                         ConsolePresenter consolePresenter,
                         GitPresenter gitPresenter,
                         MisodePresenter misodePresenter, BlockbenchPresenter blockbenchPresenter,
                         TranslationPresenter translationPresenter, SoundsPresenter soundsPresenter,
                         MinecraftWorlds worlds,
                         SettingsPresenter settingsPresenter, ProjectSettingsPresenter projectSettingsPresenter,
                         SearchPresenter searchPresenter, DataPackIndexer dataPackIndexer,
                         SymbolIndexer symbolIndexer, VanillaPresenter vanillaPresenter,
                         OutlinePresenter outlinePresenter,
                         UpdatePresenter updatePresenter, NewItemPresenter newItemPresenter,
                         StructureCopyPresenter structureCopyPresenter,
                         RecentFolders recentFolders,
                         LanguagesProvider languages, UiExecutor ui, StatusLine statusLine,
                         AppLifecycle lifecycle, IntelliPProperties properties) {
        this.editorPresenter = editorPresenter;
        this.newProjectPresenter = newProjectPresenter;
        this.projectTreePresenter = projectTreePresenter;
        this.workspace = workspace;
        this.navigator = navigator;
        this.consolePresenter = consolePresenter;
        this.gitPresenter = gitPresenter;
        this.misodePresenter = misodePresenter;
        this.blockbenchPresenter = blockbenchPresenter;
        this.translationPresenter = translationPresenter;
        this.soundsPresenter = soundsPresenter;
        this.worlds = worlds;
        this.settingsPresenter = settingsPresenter;
        this.projectSettingsPresenter = projectSettingsPresenter;
        this.searchPresenter = searchPresenter;
        this.dataPackIndexer = dataPackIndexer;
        this.symbolIndexer = symbolIndexer;
        this.vanillaPresenter = vanillaPresenter;
        this.outlinePresenter = outlinePresenter;
        this.updatePresenter = updatePresenter;
        this.newItemPresenter = newItemPresenter;
        this.structureCopyPresenter = structureCopyPresenter;
        this.minecraftCache = properties.minecraft().resolvedCacheDir().toAbsolutePath().normalize();
        this.recentFolders = recentFolders;
        this.languages = languages;
        this.ui = ui;
        this.statusLine = statusLine;
        this.lifecycle = lifecycle;
        this.projectsLocation = properties.projects().resolvedLocation();
        this.reopenLast = properties.projects().reopenLast();
    }

    /** Binds the view and shows it. Must be called on the UI thread. */
    public void attach(MainView view) {
        this.view = view;
        view.setListener(this);
        statusLine.bind(view::setBackgroundStatus);
        navigator.bindFocus(view::focusEditor);
        settingsPresenter.attach(view.settings(), new SettingsPresenter.Host() {
            @Override
            public void applyTheme(Theme theme) {
                view.applyTheme(theme);
            }

            @Override
            public void setTreeIndent(int treeIndent) {
                view.projectTree().setTreeIndent(treeIndent);
            }

            @Override
            public void setWordWrap(boolean wordWrap) {
                editorPresenter.setWordWrap(wordWrap);
            }

            @Override
            public void applyKeymap(Keymap keymap) {
                view.applyKeymap(keymap);
            }

            @Override
            public void setSidebars(SidebarWidths widths) {
                editorPresenter.setSidebars(widths);
            }
        });
        editorPresenter.setSidebarsObserver(settingsPresenter::sidebarsResized);
        projectSettingsPresenter.attach(view.projectSettings(), editorPresenter);
        searchPresenter.attach(view.search(), editorPresenter, editorPresenter::openFiles);
        view.setGrammarDescription(languages.languages().game().description());
        view.setCaretPosition(1, 1);
        editorPresenter.setCaretObserver((line, column) -> {
            view.setCaretPosition(line, column);
            outlinePresenter.caretMoved(line, column);
        });
        editorPresenter.setProblemObserver(view::setProblemCount);
        editorPresenter.setLinkObserver(this::openLink);
        editorPresenter.setNewFileObserver(projectTreePresenter::onNewFileRequested);
        editorPresenter.setTabsObserver(() -> {
            rememberOpenFiles();
            gitPresenter.openFilesChanged();
        });
        editorPresenter.setProjectRoot(workspace::root);
        // Models open in Blockbench, not in misode's model generator.
        misodePresenter.setClaimedFiles(file -> blockbenchPresenter.claims(file) || soundsPresenter.claims(file));
        misodePresenter.attach(view.misode(), editorPresenter);
        blockbenchPresenter.attach(view.blockbench(), editorPresenter, this::onSaveRequested);
        translationPresenter.attach(view.translations(), editorPresenter);
        soundsPresenter.attach(view.sounds(), editorPresenter, new SoundsPresenter.Host() {
            @Override
            public ProjectSymbols projectSymbols() {
                return editorPresenter.projectLanguages().projectSymbols();
            }

            @Override
            public Path gameDirectory() {
                return worlds.gameDirectory();
            }

            @Override
            public void translationKeyActivated(String key) {
                translationPresenter.translationKeyActivated(key);
            }

            @Override
            public void showLine(int line) {
                editorPresenter.goToLine(line);
                view.focusEditor();
            }
        });
        // The presenters that show the active document another way, told in this order.
        List.of(misodePresenter, blockbenchPresenter, translationPresenter, soundsPresenter, outlinePresenter)
                .forEach(editorPresenter::addDocumentObserver);
        editorPresenter.addDocumentObserver(new DocumentObserver() {
            @Override
            public void documentOpened(Path file, String text) {
                view.setDocumentName(editorPresenter.activeTitle().orElse(null));
                if (file != null && !restoring) {
                    projectTreePresenter.reveal(file);
                }
            }

            @Override
            public void textChanged(String text) {
            }
        });
        editorPresenter.setTextObserver(symbolIndexer::documentChanged);
        symbolIndexer.setListener(editorPresenter::setSymbols);
        dataPackIndexer.setScanListener((dataPacks, files) -> {
            symbolIndexer.projectScanned(dataPacks, files);
            gitPresenter.refreshSoon();
        });
        symbolIndexer.setResourcePacks(workspace::resourcePacks);
        editorPresenter.setReadOnlyFiles(file -> file.toAbsolutePath().normalize().startsWith(minecraftCache));
        editorPresenter.setStructureAssets(() -> {
            List<AssetSource> sources = new ArrayList<>();
            sources.add(AssetSource.folders(workspace.resourcePacks()));
            Optional<Path> clientJar = vanillaPresenter.files().clientJar();
            if (clientJar.isPresent()) {
                sources.add(AssetSource.jar(clientJar.get()));
            }
            return AssetSource.chain(sources);
        });
        editorPresenter.setStructureWorld(() -> workspace.worldStructures(workspace.structureRules()));
        outlinePresenter.attach(view.outline(), new OutlinePresenter.Host() {
            @Override
            public Optional<LanguageSupport> activeLanguage() {
                return editorPresenter.activeLanguage();
            }

            @Override
            public void moveCaret(int offset, boolean focusEditor) {
                editorPresenter.moveCaret(offset, focusEditor);
            }
        });
        editorPresenter.attach(view.editors());
        vanillaPresenter.attach(view.vanilla(), editorPresenter,
                data -> workspace.packFor(data, editorPresenter.currentFile().orElse(null)));
        dataPackIndexer.setListener(files -> {
            editorPresenter.setDataPackFiles(files);
            consolePresenter.setDataPackFiles(files);
        });
        dataPackIndexer.setAssetListener(files -> {
            editorPresenter.setResourcePackFiles(files);
            translationPresenter.filesChanged();
            soundsPresenter.filesChanged();
        });
        projectTreePresenter.attach(view.projectTree(), this);
        consolePresenter.setLinkObserver(this::openConsoleLink);
        consolePresenter.attach(view.console());
        gitPresenter.attach(view.git(), new GitPresenter.Host() {
            @Override
            public boolean saveAll() {
                return editorPresenter.saveAll();
            }

            @Override
            public void filesChanged() {
                editorPresenter.reloadFromDisk();
            }

            @Override
            public void statusChanged(GitStatus status) {
                projectTreePresenter.setGitStatus(status);
            }

            @Override
            public List<Path> openFiles() {
                return editorPresenter.openFiles();
            }

            @Override
            public void baseTextChanged(Path file, String base) {
                editorPresenter.setBaseText(file, base);
            }
        });
        view.open();
        view.setRecentProjects(recentFolders.list());
        if (reopenLast) {
            recentFolders.list().stream().findFirst().ifPresent(this::openFolder);
        }
        if (workspace.root().isEmpty()) {
            projectSettingsPresenter.projectOpened(null);
        }
        updatePresenter.attach(view.updates(), () -> {
            editorPresenter.saveAll();
            onExitRequested();
        });
        updatePresenter.startupCheck();
    }

    /** Remembers the editor's tabs as the open folder's, so the next startup or opening of the folder reopens them. */
    private void rememberOpenFiles() {
        Optional<Path> root = workspace.root();
        if (root.isPresent() && !restoring) {
            recentFolders.filesOpened(root.get(), editorPresenter.openFiles(), editorPresenter.currentFile().orElse(null));
        }
    }

    /** Reopens the tabs that were open in {@code folder}, the active one last. Tabs already open stay. */
    private void reopenFiles(Path folder) {
        List<Path> files = recentFolders.openFiles(folder);
        Optional<Path> last = recentFolders.lastFile(folder);
        restoring = true;
        try {
            for (Path file : files) {
                try {
                    editorPresenter.openFile(file);
                } catch (IOException e) {
                    view.setBackgroundStatus("Cannot open " + file.getFileName() + ": " + e.getMessage(), false);
                }
            }
        } finally {
            restoring = false;
        }
        last.ifPresentOrElse(file -> openFile(file, false), this::rememberOpenFiles);
    }

    @Override
    public void onThemeSelected(Theme theme) {
        settingsPresenter.onThemeChanged(theme);
    }

    @Override
    public void onSettingsRequested() {
        settingsPresenter.open();
    }

    @Override
    public void onProjectSettingsRequested() {
        projectSettingsPresenter.open();
    }

    @Override
    public void onFindInFilesRequested() {
        searchPresenter.open(SearchView.Mode.TEXT);
    }

    @Override
    public void onGoToFileRequested() {
        searchPresenter.open(SearchView.Mode.FILES);
    }

    @Override
    public void onFindUsagesRequested() {
        editorPresenter.linkAtCaret().flatMap(DocumentLink::symbol).ifPresentOrElse(this::showUsages,
                () -> view.setBackgroundStatus("Find Usages: put the caret on an objective, tag, storage or macro parameter",
                        false));
    }

    @Override
    public void onNewItemRequested() {
        if (workspace.root().isEmpty()) {
            view.setBackgroundStatus("Open a project first: a new item goes into its packs", false);
            return;
        }
        newItemPresenter.attach(view.createNewItemView(), editorPresenter, new NewItemPresenter.Host() {
            @Override
            public Optional<Path> dataFolder() {
                return workspace.dataFolderFor(editorPresenter.currentFile().orElse(null));
            }

            @Override
            public void created(ItemBoilerplate item, ItemBoilerplate.Files files) {
                dataPackIndexer.refresh();
                openFile(files.lootTable(), true);
                view.setBackgroundStatus("Created item " + item.id() + " (loot table " + item.lootTableId()
                        + (files.itemDefinition() == null ? "; no resource pack, so no model" : "") + ")", false);
            }
        });
    }

    @Override
    public void onCopyStructuresRequested() {
        structureCopyPresenter.attach(view::createStructureCopyView, files -> {
            dataPackIndexer.refresh();
            view.setBackgroundStatus("Copied " + files.size() + (files.size() == 1 ? " structure" : " structures")
                    + " from the world", false);
        });
    }

    @Override
    public void onExitRequested() {
        lifecycle.exit();
    }

    @Override
    public void onNewProjectRequested() {
        newProjectPresenter.attach(view.createNewProjectView(), this::openProject);
    }

    @Override
    public void onOpenFolderRequested() {
        Path start = workspace.root().map(Path::getParent).orElse(projectsLocation);
        view.chooseFolder("Open Folder", start).ifPresent(this::openFolder);
    }

    @Override
    public void onRecentProjectSelected(Path folder) {
        if (java.nio.file.Files.isDirectory(folder)) {
            openFolder(folder);
        } else {
            view.setBackgroundStatus("Folder no longer exists: " + folder, false);
            view.setRecentProjects(recentFolders.list());
        }
    }

    @Override
    public void openFolderRequested() {
        onOpenFolderRequested();
    }

    /**
     * Before another folder opens: remembers the open folder's tabs, then saves and closes them, so they come back when
     * that folder opens again and never mix with the next folder's. Tabs that cannot be saved stay open.
     */
    private void leaveProject(Path next) {
        Optional<Path> root = workspace.root();
        if (root.isPresent() && root.get().equals(next.toAbsolutePath().normalize())) {
            return;
        }
        rememberOpenFiles();
        restoring = true;
        try {
            if (!editorPresenter.closeAll()) {
                view.setBackgroundStatus("Some tabs could not be saved and stay open", false);
            }
        } finally {
            restoring = false;
        }
    }

    /** Shows {@code folder} in the project tree and reopens its tabs, after closing the previous folder's. */
    void openFolder(Path folder) {
        Path name = folder.getFileName();
        enterProject(folder, name == null ? folder.toString() : name.toString());
        view.setBackgroundStatus("Opened " + folder, false);
        reopenFiles(folder);
    }

    /**
     * What every way of opening a project does: closes the previous project's tabs, opens {@code folder} in the
     * {@link Workspace} (whose event reaches the project tree, the pack index, misode, project settings and git) and
     * puts it first in File → Recent Projects.
     */
    private void enterProject(Path folder, String name) {
        leaveProject(folder);
        view.setProjectName(name);
        workspace.open(folder);
        recentFolders.opened(folder);
        view.setRecentProjects(recentFolders.list());
    }

    /** Opens the file a Ctrl+clicked link points at, found in the open project's data or resource packs. */
    void openLink(DocumentLink link) {
        if (link.root() == DocumentLink.Root.SYMBOL) {
            link.symbol().ifPresent(key -> openSymbol(key, link.isDefinition()));
            return;
        }
        if (link.root() == DocumentLink.Root.TRANSLATION) {
            translationPresenter.translationKeyActivated(link.path());
            return;
        }
        Optional<Path> target = link.root() == DocumentLink.Root.ASSETS
                ? workspace.resolveAsset(link.path()) : workspace.resolve(link.path());
        if (target.isPresent() && Files.isRegularFile(target.get())) {
            openFile(target.get(), true);
        } else if (!vanillaPresenter.open(link.displayPath())) {
            // no project file and no vanilla one (which opens read-only, read out of the game's jar)
            if (!link.exists()) {
                offerToCreate(link);
            } else {
                view.setBackgroundStatus("Cannot find " + link.target() + " (" + link.displayPath() + ") in the project",
                        false);
            }
        }
    }

    /**
     * Ctrl+click on an objective, tag, storage or macro parameter: goes to where the project creates it; on the mention
     * that creates it, or when nothing does, shows its usages instead (like JetBrains on a declaration).
     */
    private void openSymbol(SymbolKey key, boolean definition) {
        List<SymbolIndex.Occurrence> definitions = symbolIndexer.index().definitions(key);
        if (definition || definitions.isEmpty()) {
            if (definitions.isEmpty()) {
                view.setBackgroundStatus("No function of the project creates the " + key.describe(), false);
            }
            showUsages(key);
            return;
        }
        SymbolIndex.Occurrence target = definitions.getFirst();
        openFile(target.file(), true);
        if (sameFile(target.file(), editorPresenter.currentFile().orElse(null))) {
            editorPresenter.select(target.line(), target.start(), target.end() - target.start());
        }
        if (definitions.size() > 1) {
            view.setBackgroundStatus("The " + key.describe() + " is created in " + definitions.size()
                    + " places; Alt+F7 lists them all", false);
        }
    }

    /** Lists every mention of {@code key} in the search window. */
    private void showUsages(SymbolKey key) {
        Path root = workspace.root().orElse(null);
        List<SearchView.Result> results = symbolIndexer.index().usages(key).stream().map(occurrence -> {
            String line = occurrence.lineText();
            int indent = 0;
            while (indent < occurrence.start() && Character.isWhitespace(line.charAt(indent))) {
                indent++;
            }
            Path file = occurrence.file();
            String location = root != null && file.startsWith(root) ? root.relativize(file).toString() : file.toString();
            return new SearchView.Result(file, location.replace('\\', '/') + (occurrence.use().definition() ? "  (creates)" : ""),
                    occurrence.line() + 1, line.substring(indent), occurrence.start() - indent, occurrence.end() - indent);
        }).toList();
        searchPresenter.showUsages("Usages of " + key.describe(), results);
    }

    private static boolean sameFile(Path a, Path b) {
        return a != null && b != null && a.toAbsolutePath().normalize().equals(b.toAbsolutePath().normalize());
    }

    /** The function a link names does not exist: asks, then creates it in the data pack of the open file and opens it. */
    private void offerToCreate(DocumentLink link) {
        Optional<Path> data = workspace.dataFolderFor(editorPresenter.currentFile().orElse(null));
        if (data.isEmpty()) {
            view.setBackgroundStatus("Cannot find " + link.target() + ": the project has no data pack to create it in", false);
            return;
        }
        Path file = data.get().resolve(link.path()).normalize();
        if (!file.startsWith(data.get())
                || !view.confirm("Create function", """
                        %s does not exist.

                        Create %s?""".formatted(link.target(), link.displayPath()), "Create")) {
            return;
        }
        try {
            Files.createDirectories(file.getParent());
            Files.createFile(file);
        } catch (IOException | RuntimeException e) {
            view.setBackgroundStatus("Cannot create " + link.target() + ": " + e.getMessage(), false);
            return;
        }
        dataPackIndexer.refresh();
        openFile(file, true);
    }

    /** Opens the file a link in the Minecraft log points at, at the line the error names. */
    void openConsoleLink(ConsoleLine.Link link) {
        Optional<Path> target = workspace.resolve(link.dataPath());
        if (target.isPresent() && Files.isRegularFile(target.get())) {
            navigator.open(target.get(), link.line());
        } else {
            view.setBackgroundStatus("Cannot find " + link.target() + " (data/" + link.dataPath() + ") in the project", false);
        }
    }

    @Override
    public void openFile(Path file, boolean focusEditor) {
        navigator.open(file, 0, focusEditor);
    }

    @Override
    public void pathMoved(Path from, Path to) {
        if (editorPresenter.fileMoved(from, to)) {
            view.setDocumentName(editorPresenter.activeTitle().orElse(null));
            rememberOpenFiles();
        }
    }

    @Override
    public void pathDeleted(Path path) {
        if (editorPresenter.fileDeleted(path)) {
            view.setDocumentName(editorPresenter.activeTitle().orElse(null));
        }
    }

    @Override
    public void onSaveRequested() {
        try {
            Optional<Path> saved = editorPresenter.save();
            view.setBackgroundStatus(saved.map(path -> "Saved " + path.getFileName())
                    .orElse("Nothing to save: no file is open"), false);
            gitPresenter.refreshSoon();
        } catch (IOException e) {
            view.setBackgroundStatus("Could not save: " + e.getMessage(), false);
        }
    }

    /** Opens a project that was just created: its folder goes into the project tree, its main function into the editor. */
    void openProject(CreatedProject created) {
        enterProject(created.root(), created.name());
        try {
            editorPresenter.openFile(created.mainFunction());
        } catch (IOException e) {
            view.setBackgroundStatus("Created " + created.root() + ", but could not open "
                    + created.mainFunction().getFileName() + ": " + e.getMessage(), false);
            return;
        }
        projectTreePresenter.reveal(created.mainFunction());
        StringBuilder status = new StringBuilder("Created project ").append(created.name());
        if (!created.notes().isEmpty()) {
            status.append(", ").append(String.join(", ", created.notes()));
        }
        if (!created.warnings().isEmpty()) {
            status.append(". Warnings: ").append(String.join("; ", created.warnings()));
        }
        view.setBackgroundStatus(status.toString(), false);
        if (created.linked()) {
            view.showWarning(RelaunchWarning.TITLE, RelaunchWarning.MESSAGE);
        }
    }

    @EventListener
    public void onStatus(MinecraftDataStatusEvent event) {
        MainView current = view;
        if (current != null) {
            ui.execute(() -> current.setBackgroundStatus(event.message(), event.busy()));
        }
    }

    @EventListener
    public void onMinecraftDataChanged(MinecraftDataChangedEvent event) {
        MainView current = view;
        if (current != null) {
            ui.execute(() -> current.setGrammarDescription(event.languages().game().description()));
        }
    }
}
