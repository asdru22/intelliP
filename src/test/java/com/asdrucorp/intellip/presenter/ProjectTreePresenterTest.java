package com.asdrucorp.intellip.presenter;

import com.asdrucorp.intellip.git.GitChange;
import com.asdrucorp.intellip.git.GitStatus;
import com.asdrucorp.intellip.project.FileEntry;
import com.asdrucorp.intellip.project.FileManager;
import com.asdrucorp.intellip.project.FileWatcher;
import com.asdrucorp.intellip.project.ProjectFiles;
import org.assertj.core.groups.Tuple;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;

class ProjectTreePresenterTest {

    /** Hand-written fake view: keeps the children pushed for each folder and records requests. */
    static final class FakeTreeView implements ProjectTreeView {
        Listener listener;
        boolean empty;
        Path root;
        final Map<Path, List<FileEntry>> children = new HashMap<>();
        Path createParent;
        Boolean createFolder;
        Path renaming;
        Path revealed;
        String clipboard;
        boolean answer = true;
        String lastQuestion;
        String title;
        List<Section> sections = List.of();
        Path shownSection;
        boolean packTabsEnabled;
        boolean packTabsAvailable;

        @Override
        public void setListener(Listener listener) {
            this.listener = listener;
        }

        @Override
        public void showEmpty() {
            empty = true;
        }

        @Override
        public void setRoot(Path root, String name) {
            this.root = root;
            title = name;
            empty = false;
            children.clear();
            sections = List.of();
        }

        @Override
        public void setSections(List<Section> sections) {
            this.sections = sections;
        }

        @Override
        public void showSection(Path root) {
            shownSection = root;
        }

        @Override
        public void setPackTabs(boolean enabled, boolean available) {
            packTabsEnabled = enabled;
            packTabsAvailable = available;
        }

        List<Path> sectionRoots() {
            return sections.stream().map(Section::root).toList();
        }

        @Override
        public void setChildren(Path directory, List<FileEntry> entries) {
            children.put(directory, entries);
        }

        @Override
        public void startCreate(Path parent, boolean folder) {
            createParent = parent;
            createFolder = folder;
        }

        @Override
        public void startRename(Path path) {
            renaming = path;
        }

        @Override
        public void reveal(Path path) {
            revealed = path;
        }

        final List<String> errors = new ArrayList<>();

        @Override
        public boolean confirm(String title, String message, String confirmLabel) {
            lastQuestion = message;
            return answer;
        }

        @Override
        public void showError(String message) {
            errors.add(message);
        }

        @Override
        public void copyToClipboard(String text) {
            clipboard = text;
        }

        @Override
        public void setTreeIndent(int treeIndent) {
        }

        @Override
        public void setDataFolders(Set<String> folders) {
        }

        Map<Path, GitChange.Kind> statuses = Map.of();

        @Override
        public void setFileStatuses(Map<Path, GitChange.Kind> statuses) {
            this.statuses = statuses;
        }

        List<String> names(Path directory) {
            return children.getOrDefault(directory, List.of()).stream().map(FileEntry::name).toList();
        }
    }

    static final class FakeWatcher implements FileWatcher {
        final Set<Path> watched = new LinkedHashSet<>();
        Consumer<Set<Path>> callback;
        boolean closed;

        @Override
        public void watch(Path directory) {
            watched.add(directory);
        }

        @Override
        public void close() {
            closed = true;
        }
    }

    static final class FakeHost implements ProjectTreePresenter.Host {
        final List<String> events = new ArrayList<>();

        @Override
        public void openFile(Path file, boolean focusEditor) {
            events.add("open " + file.getFileName() + (focusEditor ? " focused" : ""));
        }

        @Override
        public void openFolderRequested() {
            events.add("open folder");
        }

        @Override
        public void pathMoved(Path from, Path to) {
            events.add("moved " + from.getFileName() + " -> " + to.getFileName());
        }

        @Override
        public void pathDeleted(Path path) {
            events.add("deleted " + path.getFileName());
        }
    }

    static final class FakeFileManager implements FileManager {
        boolean trash = true;
        final List<Path> trashed = new ArrayList<>();

        @Override
        public boolean supportsTrash() {
            return trash;
        }

        @Override
        public String trashName() {
            return "Recycle Bin";
        }

        @Override
        public void moveToTrash(Path path) throws IOException {
            trashed.add(path);
            Files.delete(path);
        }

        @Override
        public void reveal(Path path) {
        }
    }

    @TempDir
    Path tempDir;

    private Path root;
    private final FakeTreeView view = new FakeTreeView();
    private final FakeWatcher watcher = new FakeWatcher();
    private final FakeHost host = new FakeHost();
    private final FakeFileManager fileManager = new FakeFileManager();
    private ProjectTreePresenter presenter;

    @BeforeEach
    void setUp() throws IOException {
        root = tempDir.toAbsolutePath().normalize().resolve("project");
        Files.createDirectories(root.resolve("datapack/data/ns/function"));
        Files.writeString(root.resolve("datapack/pack.mcmeta"), "{}");
        Files.writeString(root.resolve("datapack/data/ns/function/load.mcfunction"), "say hi");
        Files.createDirectories(root.resolve(".git"));
        Files.writeString(root.resolve("README.md"), "");
        FileWatcher.Factory factory = (folder, callback) -> {
            watcher.callback = callback;
            return watcher;
        };
        presenter = new ProjectTreePresenter(new ProjectFiles(List.of(".git")), factory, fileManager, Runnable::run, Runnable::run, true);
        presenter.attach(view, host);
    }

    @Test
    void attachShowsTheEmptyState() {
        assertThat(view.listener).isSameAs(presenter);
        assertThat(view.empty).isTrue();
        view.listener.onOpenFolderRequested();
        assertThat(host.events).containsExactly("open folder");
    }

    @Test
    void openingAFolderShowsAndWatchesItsChildren() {
        presenter.open(root);

        assertThat(view.root).isEqualTo(root);
        assertThat(view.names(root)).containsExactly("datapack", "README.md");
        assertThat(watcher.watched).containsExactly(root);
    }

    @Test
    void colorsChangedFilesAndTheFoldersAboveThem() {
        presenter.open(root);
        presenter.setGitStatus(new GitStatus("main", "abc", null, 0, 0, List.of(
                new GitChange("datapack/data/ns/function/load.mcfunction",
                        GitChange.Kind.MODIFIED),
                new GitChange("datapack/data/ns/gone.json",
                        GitChange.Kind.DELETED),
                new GitChange("README.md",
                        GitChange.Kind.UNTRACKED)), false));

        assertThat(view.statuses).containsOnly(
                Map.entry(root.resolve("datapack/data/ns/function/load.mcfunction"), GitChange.Kind.MODIFIED),
                Map.entry(root.resolve("datapack/data/ns/function"), GitChange.Kind.MODIFIED),
                Map.entry(root.resolve("datapack/data/ns"), GitChange.Kind.MODIFIED),
                Map.entry(root.resolve("datapack/data"), GitChange.Kind.MODIFIED),
                Map.entry(root.resolve("datapack"), GitChange.Kind.MODIFIED),
                Map.entry(root.resolve("README.md"), GitChange.Kind.UNTRACKED));

        presenter.setGitStatus(null);
        assertThat(view.statuses).isEmpty();
    }

    @Test
    void expandingLoadsAndWatchesTheFolder() {
        presenter.open(root);
        Path datapack = root.resolve("datapack");

        view.listener.onExpanded(datapack);

        assertThat(view.names(datapack)).containsExactly("data", "pack.mcmeta");
        assertThat(watcher.watched).containsExactly(root, datapack);
    }

    @Test
    void changesOnDiskReachTheTree() throws IOException {
        presenter.open(root);
        Files.writeString(root.resolve("notes.txt"), "");
        Files.createDirectories(root.resolve("datapack/new_folder"));

        watcher.callback.accept(Set.of(root, root.resolve("datapack")));

        assertThat(view.names(root)).containsExactly("datapack", "notes.txt", "README.md");
        assertThat(view.children).doesNotContainKey(root.resolve("datapack"));
    }

    @Test
    void openingAnotherFolderStopsTheOldWatcher() throws IOException {
        presenter.open(root);
        Path other = Files.createDirectories(tempDir.resolve("other"));
        presenter.open(other);
        assertThat(watcher.closed).isTrue();
        assertThat(view.root).isEqualTo(other);
    }

    @Test
    void newFileGoesNextToTheSelectedFile() {
        presenter.open(root);
        Path load = root.resolve("datapack/data/ns/function/load.mcfunction");

        view.listener.onNewFileRequested(load);

        assertThat(view.createParent).isEqualTo(load.getParent());
        assertThat(view.createFolder).isFalse();
        // every folder on the way was loaded so the view can show the input there
        assertThat(view.children).containsKeys(root.resolve("datapack"), root.resolve("datapack/data/ns"));
    }

    @Test
    void newFileWithSlashesCreatesFoldersOpensTheFileAndRevealsIt() {
        presenter.open(root);
        Path function = root.resolve("datapack/data/ns/function");

        assertThat(view.listener.validateNewName(function, "load.mcfunction", false)).contains("already exists");
        view.listener.onCreateCommitted(function, "util/math/sqrt.mcfunction", false);

        Path created = function.resolve("util/math/sqrt.mcfunction");
        assertThat(created).isRegularFile();
        assertThat(view.revealed).isEqualTo(created);
        assertThat(view.names(function.resolve("util/math"))).containsExactly("sqrt.mcfunction");
        assertThat(host.events).containsExactly("open sqrt.mcfunction focused");
    }

    @Test
    void aNewFileWithoutExtensionGetsTheOneItsFolderImplies() {
        presenter.open(root);
        Path function = root.resolve("datapack/data/ns/function");

        assertThat(view.listener.newFileExtension(function, "tick")).isEqualTo(".mcfunction");
        assertThat(view.listener.validateNewName(function, "load", false)).contains("already exists");
        assertThat(view.listener.validateNewName(function, "load", true)).isNull();
        view.listener.onCreateCommitted(function, "tick", false);
        view.listener.onCreateCommitted(function, "notes.txt", false);

        assertThat(function.resolve("tick.mcfunction")).isRegularFile();
        assertThat(function.resolve("notes.txt")).isRegularFile();
        assertThat(host.events).containsExactly("open tick.mcfunction focused", "open notes.txt focused");
    }

    @Test
    void aNewFolderNeverGetsAnExtension() {
        presenter.open(root);
        Path function = root.resolve("datapack/data/ns/function");

        view.listener.onCreateCommitted(function, "util", true);

        assertThat(function.resolve("util")).isDirectory();
    }

    @Test
    void aTrailingSlashCreatesAFolderAndOpensNothing() {
        presenter.open(root);

        view.listener.onCreateCommitted(root, "resourcepack/", false);

        assertThat(root.resolve("resourcepack")).isDirectory();
        assertThat(view.names(root)).containsExactly("datapack", "resourcepack", "README.md");
        assertThat(view.revealed).isEqualTo(root.resolve("resourcepack"));
        assertThat(host.events).isEmpty();
    }

    @Test
    void renameMovesTheFileAndTellsTheHost() {
        presenter.open(root);
        Path readme = root.resolve("README.md");

        view.listener.onRenameRequested(readme);
        assertThat(view.renaming).isEqualTo(readme);
        view.listener.onRenameCommitted(readme, "CHANGELOG.md");

        assertThat(root.resolve("CHANGELOG.md")).exists();
        assertThat(view.names(root)).containsExactly("datapack", "CHANGELOG.md");
        assertThat(view.revealed).isEqualTo(root.resolve("CHANGELOG.md"));
        assertThat(host.events).containsExactly("moved README.md -> CHANGELOG.md");
    }

    @Test
    void theRootCannotBeRenamedOrDeleted() {
        presenter.open(root);
        view.listener.onRenameRequested(root);
        view.listener.onDeleteRequested(List.of(root));
        assertThat(view.renaming).isNull();
        assertThat(view.lastQuestion).isNull();
        assertThat(root).isDirectory();
    }

    @Test
    void deleteAsksThenMovesToTheTrash() {
        presenter.open(root);
        Path readme = root.resolve("README.md");

        view.answer = false;
        view.listener.onDeleteRequested(List.of(readme));
        assertThat(readme).exists();
        assertThat(view.lastQuestion).contains("README.md").contains("Recycle Bin");

        view.answer = true;
        view.listener.onDeleteRequested(List.of(readme));
        assertThat(readme).doesNotExist();
        assertThat(fileManager.trashed).containsExactly(readme);
        assertThat(view.names(root)).containsExactly("datapack");
        assertThat(host.events).containsExactly("deleted README.md");
    }

    @Test
    void withoutATrashDeleteIsPermanentAndSaysSo() {
        fileManager.trash = false;
        presenter.open(root);
        Path datapack = root.resolve("datapack");

        view.listener.onDeleteRequested(List.of(datapack, datapack.resolve("pack.mcmeta")));

        assertThat(view.lastQuestion).contains("cannot be undone");
        assertThat(datapack).doesNotExist();
        assertThat(fileManager.trashed).isEmpty();
    }

    @Test
    void dragAndDropMovesAfterConfirming() {
        presenter.open(root);
        Path readme = root.resolve("README.md");
        Path datapack = root.resolve("datapack");

        view.listener.onMoveRequested(List.of(readme), datapack);

        assertThat(datapack.resolve("README.md")).exists();
        assertThat(view.lastQuestion).contains("'README.md' into 'datapack'");
        assertThat(host.events).containsExactly("moved README.md -> README.md");
        assertThat(view.revealed).isEqualTo(datapack.resolve("README.md"));
    }

    @Test
    void undoMovesBackAndRedoMovesAgain() {
        presenter.open(root);
        Path readme = root.resolve("README.md");
        Path datapack = root.resolve("datapack");
        view.listener.onMoveRequested(List.of(readme), datapack);
        host.events.clear();

        view.listener.onUndoRequested();
        assertThat(readme).exists();
        assertThat(datapack.resolve("README.md")).doesNotExist();
        assertThat(host.events).containsExactly("moved README.md -> README.md");
        assertThat(view.revealed).isEqualTo(readme);

        view.listener.onRedoRequested();
        assertThat(readme).doesNotExist();
        assertThat(datapack.resolve("README.md")).exists();

        view.listener.onUndoRequested();
        view.listener.onUndoRequested();
        assertThat(readme).exists();
        assertThat(view.errors).isEmpty();
    }

    @Test
    void undoRenamesBackAndANewChangeDropsTheRedo() {
        presenter.open(root);
        Path readme = root.resolve("README.md");
        view.listener.onRenameCommitted(readme, "CHANGELOG.md");

        view.listener.onUndoRequested();
        assertThat(readme).exists();
        assertThat(root.resolve("CHANGELOG.md")).doesNotExist();

        view.listener.onRenameCommitted(readme, "NOTES.md");
        view.listener.onRedoRequested();
        assertThat(root.resolve("NOTES.md")).exists();
        assertThat(root.resolve("CHANGELOG.md")).doesNotExist();
    }

    @Test
    void undoOfAFileMovedElsewhereMeanwhileShowsAnError() throws IOException {
        presenter.open(root);
        Path readme = root.resolve("README.md");
        Path datapack = root.resolve("datapack");
        view.listener.onMoveRequested(List.of(readme), datapack);
        Files.delete(datapack.resolve("README.md"));

        view.listener.onUndoRequested();

        assertThat(readme).doesNotExist();
        assertThat(view.errors).anySatisfy(error -> assertThat(error).contains("Could not undo moving 'README.md'"));
    }

    @Test
    void movingAFolderIntoItselfOrItsOwnParentDoesNothing() {
        presenter.open(root);
        Path datapack = root.resolve("datapack");

        view.listener.onMoveRequested(List.of(datapack), datapack.resolve("data"));
        view.listener.onMoveRequested(List.of(datapack), root);

        assertThat(view.lastQuestion).isNull();
        assertThat(datapack).isDirectory();
    }

    @Test
    void droppedFilesAreCopied() throws IOException {
        presenter.open(root);
        Path outside = Files.writeString(Files.createDirectories(tempDir.resolve("downloads")).resolve("icon.png"), "png");

        view.listener.onCopyRequested(List.of(outside), root);

        assertThat(root.resolve("icon.png")).hasContent("png");
        assertThat(outside).exists();
        assertThat(view.names(root)).contains("icon.png");
    }

    @Test
    void copiesAbsoluteAndRelativePaths() {
        presenter.open(root);
        Path load = root.resolve("datapack/data/ns/function/load.mcfunction");

        view.listener.onCopyPathRequested(List.of(load), true);
        assertThat(view.clipboard).isEqualTo(Path.of("datapack", "data", "ns", "function", "load.mcfunction").toString());

        view.listener.onCopyPathRequested(List.of(load), false);
        assertThat(view.clipboard).isEqualTo(load.toString());
    }

    @Test
    void clickingAFileOpensIt() {
        presenter.open(root);
        view.listener.onOpenRequested(root.resolve("README.md"));
        assertThat(host.events).containsExactly("open README.md");
    }

    @Test
    void revealLoadsTheFoldersAbove() {
        presenter.open(root);
        Path load = root.resolve("datapack/data/ns/function/load.mcfunction");

        presenter.reveal(load);

        assertThat(view.revealed).isEqualTo(load);
        assertThat(view.names(load.getParent())).containsExactly("load.mcfunction");
    }

    // --- title and pack tabs ---

    @Test
    void theTitleIsTheFolderNameAndOnePackShowsTheWholeProject() {
        presenter.open(root);

        assertThat(view.title).isEqualTo("project");
        assertThat(view.sectionRoots()).containsExactly(root);
        assertThat(view.shownSection).isEqualTo(root);
        assertThat(view.packTabsAvailable).isFalse();
    }

    @Test
    void aDataPackAndAResourcePackBecomeTabs() throws IOException {
        addResourcePack();

        presenter.open(root);

        assertThat(view.sections).extracting(ProjectTreeView.Section::label, ProjectTreeView.Section::description)
                .containsExactly(Tuple.tuple("datapack", "Data pack"),
                        Tuple.tuple("resourcepack", "Resource pack"));
        assertThat(view.shownSection).isEqualTo(root.resolve("datapack"));
        assertThat(view.names(root.resolve("datapack"))).containsExactly("data", "pack.mcmeta");
        assertThat(view.names(root.resolve("resourcepack"))).containsExactly("assets", "pack.mcmeta");
        assertThat(view.packTabsEnabled).isTrue();
        assertThat(view.packTabsAvailable).isTrue();
    }

    @Test
    void clickingATabShowsThatPack() throws IOException {
        addResourcePack();
        presenter.open(root);

        view.listener.onSectionSelected(root.resolve("resourcepack"));

        assertThat(view.shownSection).isEqualTo(root.resolve("resourcepack"));
    }

    @Test
    void newFileWithNothingSelectedGoesIntoTheVisiblePack() throws IOException {
        addResourcePack();
        presenter.open(root);
        view.listener.onSectionSelected(root.resolve("resourcepack"));

        view.listener.onNewFileRequested(null);

        assertThat(view.createParent).isEqualTo(root.resolve("resourcepack"));
    }

    @Test
    void revealingAFileInTheOtherPackSwitchesTabs() throws IOException {
        addResourcePack();
        Path model = Files.writeString(root.resolve("resourcepack/assets/model.json"), "{}");
        presenter.open(root);

        presenter.reveal(model);

        assertThat(view.shownSection).isEqualTo(root.resolve("resourcepack"));
        assertThat(view.revealed).isEqualTo(model);
    }

    @Test
    void turningTabsOffShowsTheWholeProjectAgain() throws IOException {
        addResourcePack();
        presenter.open(root);

        view.listener.onPackTabsToggled(false);

        assertThat(view.sectionRoots()).containsExactly(root);
        assertThat(view.shownSection).isEqualTo(root);
        assertThat(view.packTabsEnabled).isFalse();
        assertThat(view.packTabsAvailable).isTrue();
    }

    @Test
    void aResourcePackCreatedOnDiskAddsItsTab() throws IOException {
        presenter.open(root);
        assertThat(view.sectionRoots()).containsExactly(root);

        addResourcePack();
        watcher.callback.accept(Set.of(root));

        assertThat(view.sectionRoots()).containsExactly(root.resolve("datapack"), root.resolve("resourcepack"));
    }

    private void addResourcePack() throws IOException {
        Files.createDirectories(root.resolve("resourcepack/assets"));
        Files.writeString(root.resolve("resourcepack/pack.mcmeta"), "{}");
    }
}
