package com.asdrucorp.intellip.presenter;

import com.asdrucorp.intellip.IntelliPProperties;
import com.asdrucorp.intellip.git.GitChange;
import com.asdrucorp.intellip.git.GitStatus;
import com.asdrucorp.intellip.language.DataPackLayout;
import com.asdrucorp.intellip.minecraft.MinecraftDataChangedEvent;
import com.asdrucorp.intellip.project.FileEntry;
import com.asdrucorp.intellip.project.FileManager;
import com.asdrucorp.intellip.project.FileWatcher;
import com.asdrucorp.intellip.project.NewFileExtensions;
import com.asdrucorp.intellip.project.PackFolder;
import com.asdrucorp.intellip.project.ProjectFiles;
import com.asdrucorp.intellip.project.ProjectOpenedEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.stream.Collectors;

/**
 * Drives the project tree. The tree mirrors the disk in both directions: actions in the tree change files, and a
 * {@link FileWatcher} pushes changes made anywhere else (Explorer, git, the game) back into the tree.
 *
 * <p>Only folders the user has opened are listed and watched ({@link #loaded}). Disk work runs on one background
 * thread, so listings and file operations never race each other; results return through {@link UiExecutor} and
 * are dropped if another folder was opened in the meantime ({@link #generation}).
 *
 * <p>With the pack tabs option on and at least two packs in the project folder, each pack is its own section with a
 * tab, so the data pack and the resource pack can be switched without scrolling. Otherwise the whole project is
 * one section.
 *
 * <p>Moves and renames made in the tree can be undone and redone ({@link #onUndoRequested}). Each step is the list of
 * {@code {from, to}} pairs one gesture moved; undo moves them back, last first. The history is per project folder.
 */
@Component
public class ProjectTreePresenter implements ProjectTreeView.Listener, AutoCloseable {

    /** What the tree asks of the rest of the IDE. All calls happen on the UI thread. */
    public interface Host {
        void openFile(Path file, boolean focusEditor);

        void openFolderRequested();

        /** A file or folder was renamed or moved from the tree. */
        void pathMoved(Path from, Path to);

        /** A file or folder was deleted from the tree. */
        void pathDeleted(Path path);
    }

    private static final Logger log = LoggerFactory.getLogger(ProjectTreePresenter.class);

    private final ProjectFiles files;
    private final FileWatcher.Factory watchers;
    private final FileManager fileManager;
    private final UiExecutor ui;
    private final Executor background;

    private final Set<Path> loaded = ConcurrentHashMap.newKeySet();
    private final Latest generation = new Latest();
    private volatile ProjectTreeView view;
    private volatile Host host;
    private volatile Path root;
    /** Touched only on the background thread. */
    private FileWatcher watcher;
    private volatile boolean packTabs;
    /** Roots of the sections the view shows; empty until the project folder was listed. */
    private volatile List<Path> sections = List.of();
    private volatile Path activeSection;
    /** Moves and renames that can be undone, oldest first. Touched only on the background thread. */
    private final Deque<List<Path[]>> undoable = new ArrayDeque<>();
    /** Undone moves and renames that can be redone, oldest first. Touched only on the background thread. */
    private final Deque<List<Path[]>> redoable = new ArrayDeque<>();
    /** What the active version reads below {@code data/<namespace>/}; null until grammar loaded. */
    private volatile Set<String> dataFolders;

    @Autowired
    public ProjectTreePresenter(ProjectFiles files, FileWatcher.Factory watchers, FileManager fileManager, UiExecutor ui,
                                IntelliPProperties properties, @Qualifier(Workers.PROJECT_FILES) Executor background) {
        this(files, watchers, fileManager, ui,
                background,
                properties.explorer().packTabs());
    }

    ProjectTreePresenter(ProjectFiles files, FileWatcher.Factory watchers, FileManager fileManager, UiExecutor ui,
                         Executor background, boolean packTabs) {
        this.files = files;
        this.watchers = watchers;
        this.fileManager = fileManager;
        this.ui = ui;
        this.background = background;
        this.packTabs = packTabs;
    }

    /** Binds the view. Must be called on the UI thread. */
    public void attach(ProjectTreeView view, Host host) {
        this.view = view;
        this.host = host;
        view.setListener(this);
        view.showEmpty();
        Set<String> folders = dataFolders;
        if (folders != null) {
            view.setDataFolders(folders);
        }
    }

    /** New grammar: the data folders the game reads may have changed. */
    @EventListener
    public void onMinecraftDataChanged(MinecraftDataChangedEvent event) {
        setDataPackLayout(event.languages().game().dataPackLayout());
    }

    /** Tells the view which folders the active version reads below {@code data/<namespace>/}. */
    public void setDataPackLayout(DataPackLayout layout) {
        Set<String> folders = layout.topFolders();
        dataFolders = folders;
        ui.execute(() -> {
            ProjectTreeView current = view;
            if (current != null) {
                current.setDataFolders(folders);
            }
        });
    }

    public Optional<Path> root() {
        return Optional.ofNullable(root);
    }

    @EventListener
    public void onProjectOpened(ProjectOpenedEvent event) {
        open(event.root());
    }

    /** Shows {@code folder} in the tree and starts watching it. Must be called on the UI thread. */
    public void open(Path folder) {
        Path newRoot = folder.toAbsolutePath().normalize();
        int gen = generation.next();
        root = newRoot;
        loaded.clear();
        sections = List.of();
        activeSection = null;
        view.setRoot(newRoot, displayName(newRoot));
        background.execute(() -> {
            closeWatcher();
            undoable.clear();
            redoable.clear();
            if (!generation.isCurrent(gen)) {
                return;
            }
            try {
                watcher = watchers.start(newRoot, this::onDirectoriesChanged);
            } catch (IOException e) {
                log.warn("Cannot watch {}: changes made outside the IDE will not show until Refresh", newRoot, e);
            }
            load(newRoot, gen);
        });
    }

    /**
     * Colors the files {@code status} reports changed and the folders above them, up to the project folder; null (no
     * repository) clears the colors. Deleted files have no row, but their folders are colored. UI thread.
     */
    public void setGitStatus(GitStatus status) {
        Map<Path, GitChange.Kind> statuses = new HashMap<>();
        Path current = root;
        if (status != null && current != null) {
            for (GitChange change : status.changes()) {
                Path file = current.resolve(change.path()).normalize();
                if (change.kind() != GitChange.Kind.DELETED) {
                    statuses.put(file, change.kind());
                }
                GitChange.Kind folderKind = change.kind() == GitChange.Kind.CONFLICTED
                        ? GitChange.Kind.CONFLICTED : GitChange.Kind.MODIFIED;
                for (Path folder = file.getParent(); folder != null && folder.startsWith(current)
                        && !folder.equals(current); folder = folder.getParent()) {
                    if (statuses.get(folder) != GitChange.Kind.CONFLICTED) {
                        statuses.put(folder, folderKind);
                    }
                }
            }
        }
        view.setFileStatuses(statuses);
    }

    /** Selects {@code path} in the tree, loading the folders above it. Ignored outside the open folder. */
    public void reveal(Path path) {
        Path current = root;
        Path target = path.toAbsolutePath().normalize();
        if (current == null || !target.startsWith(current)) {
            return;
        }
        int gen = generation.current();
        background.execute(() -> revealLater(target, gen));
    }

    @Override
    public void close() {
        generation.invalidate();
        background.execute(this::closeWatcher);
    }

    // --- view events ---

    @Override
    public void onOpenFolderRequested() {
        host.openFolderRequested();
    }

    @Override
    public void onExpanded(Path directory) {
        int gen = generation.current();
        background.execute(() -> load(directory, gen));
    }

    @Override
    public void onOpenRequested(Path file) {
        host.openFile(file, false);
    }

    /** New File from an editor tab's menu: creates it in the tab's folder. */
    @EventListener
    public void onEditorNewFile(EditorEvent.NewFileRequested event) {
        onNewFileRequested(event.folder());
    }

    @Override
    public void onNewFileRequested(Path selected) {
        startCreate(selected, false);
    }

    @Override
    public void onNewFolderRequested(Path selected) {
        startCreate(selected, true);
    }

    @Override
    public String validateNewName(Path parent, String name, boolean folder) {
        return files.validateNew(parent, withExtension(parent, name, folder));
    }

    @Override
    public String newFileExtension(Path parent, String name) {
        return NewFileExtensions.forNewFile(parent, name);
    }

    @Override
    public void onCreateCommitted(Path parent, String typed, boolean folder) {
        String name = withExtension(parent, typed, folder);
        String problem = files.validateNew(parent, name);
        if (problem != null) {
            view.showError(problem);
            return;
        }
        int gen = generation.current();
        background.execute(() -> {
            Path created;
            try {
                created = files.create(parent, name, folder);
            } catch (IOException | RuntimeException e) {
                showError("Could not create '" + name.strip() + "': " + e.getMessage());
                return;
            }
            reload(Set.of(parent), gen);
            revealLater(created, gen);
            if (!Files.isDirectory(created)) {
                ui.execute(() -> host.openFile(created, true));
            }
        });
    }

    @Override
    public void onRenameRequested(Path path) {
        if (!path.equals(root)) {
            view.startRename(path);
        }
    }

    @Override
    public String validateRename(Path path, String newName) {
        return files.validateRename(path, newName);
    }

    @Override
    public void onRenameCommitted(Path path, String newName) {
        if (path.equals(root)) {
            return;
        }
        int gen = generation.current();
        background.execute(() -> {
            Path renamed;
            try {
                renamed = files.rename(path, newName);
            } catch (IOException | RuntimeException e) {
                showError("Could not rename '" + path.getFileName() + "': " + e.getMessage());
                return;
            }
            if (renamed.equals(path) && renamed.toString().equals(path.toString())) {
                return;
            }
            remember(List.<Path[]>of(new Path[]{path, renamed}));
            forget(path);
            reload(Set.of(path.getParent()), gen);
            revealLater(renamed, gen);
            ui.execute(() -> host.pathMoved(path, renamed));
        });
    }

    @Override
    public void onDeleteRequested(List<Path> paths) {
        List<Path> targets = topLevel(paths);
        if (targets.isEmpty()) {
            return;
        }
        boolean trash = fileManager.supportsTrash();
        String what = targets.size() == 1
                ? "Are you sure you want to delete '" + targets.getFirst().getFileName() + "'?"
                : """
                        Are you sure you want to delete the following %d files and folders?

                        %s""".formatted(targets.size(),
                        targets.stream().map(p -> p.getFileName().toString()).collect(Collectors.joining("\n")));
        String detail = trash
                ? "You can restore " + (targets.size() == 1 ? "it" : "them") + " from the " + fileManager.trashName() + "."
                : "This cannot be undone.";
        String message = """
                %s

                %s""".formatted(what, detail);
        if (!view.confirm("Delete", message, trash ? "Move to " + fileManager.trashName() : "Delete")) {
            return;
        }
        int gen = generation.current();
        background.execute(() -> {
            List<String> problems = new ArrayList<>();
            List<Path> deleted = new ArrayList<>();
            for (Path target : targets) {
                try {
                    if (trash) {
                        fileManager.moveToTrash(target);
                    } else {
                        files.delete(target);
                    }
                    deleted.add(target);
                } catch (IOException | RuntimeException e) {
                    problems.add("Could not delete '" + target.getFileName() + "': " + e.getMessage());
                }
            }
            deleted.forEach(this::forget);
            reload(parents(targets), gen);
            ui.execute(() -> deleted.forEach(host::pathDeleted));
            showErrors(problems);
        });
    }

    @Override
    public void onMoveRequested(List<Path> sources, Path targetDirectory) {
        List<Path> moving = topLevel(sources).stream()
                .filter(source -> !targetDirectory.equals(source.getParent()))
                .filter(source -> !targetDirectory.startsWith(source))
                .toList();
        if (moving.isEmpty()) {
            return;
        }
        String what = moving.size() == 1 ? "'" + moving.getFirst().getFileName() + "'" : moving.size() + " files and folders";
        String into = targetDirectory.equals(root) ? "the project root" : "'" + targetDirectory.getFileName() + "'";
        if (!view.confirm("Move", "Are you sure you want to move " + what + " into " + into + "?", "Move")) {
            return;
        }
        int gen = generation.current();
        background.execute(() -> {
            List<String> problems = new ArrayList<>();
            List<Path[]> moved = new ArrayList<>();
            for (Path source : moving) {
                try {
                    moved.add(new Path[]{source, files.move(source, targetDirectory)});
                } catch (IOException | RuntimeException e) {
                    problems.add("Could not move '" + source.getFileName() + "': " + e.getMessage());
                }
            }
            if (!moved.isEmpty()) {
                remember(moved);
            }
            moved.forEach(pair -> forget(pair[0]));
            Set<Path> changed = parents(moving);
            changed.add(targetDirectory);
            reload(changed, gen);
            if (!moved.isEmpty()) {
                revealLater(moved.getLast()[1], gen);
            }
            ui.execute(() -> moved.forEach(pair -> host.pathMoved(pair[0], pair[1])));
            showErrors(problems);
        });
    }

    @Override
    public void onUndoRequested() {
        int gen = generation.current();
        background.execute(() -> replay(true, gen));
    }

    @Override
    public void onRedoRequested() {
        int gen = generation.current();
        background.execute(() -> replay(false, gen));
    }

    /** A new move or rename: it can be undone, and what was undone before can no longer be redone. Background thread. */
    private void remember(List<Path[]> moves) {
        undoable.addLast(List.copyOf(moves));
        redoable.clear();
    }

    /**
     * Undoes (moves every {@code to} back to its {@code from}, last first) or redoes the latest step. What could be
     * moved becomes a step of the other history, so a partly failed undo can still be redone. Background thread.
     */
    private void replay(boolean undo, int gen) {
        if (!generation.isCurrent(gen)) {
            return;
        }
        List<Path[]> step = (undo ? undoable : redoable).pollLast();
        if (step == null) {
            return;
        }
        List<Path[]> moves = new ArrayList<>();
        for (Path[] pair : step) {
            moves.add(undo ? new Path[]{pair[1], pair[0]} : pair);
        }
        if (undo) {
            moves = moves.reversed();
        }
        List<String> problems = new ArrayList<>();
        List<Path[]> done = new ArrayList<>();
        for (Path[] move : moves) {
            try {
                done.add(new Path[]{move[0], relocate(move[0], move[1])});
            } catch (IOException | RuntimeException e) {
                problems.add("Could not " + (undo ? "undo" : "redo") + " moving '" + move[0].getFileName() + "': "
                        + e.getMessage());
            }
        }
        if (!done.isEmpty()) {
            List<Path[]> original = new ArrayList<>();
            for (Path[] move : done) {
                original.add(undo ? new Path[]{move[1], move[0]} : move);
            }
            (undo ? redoable : undoable).addLast(List.copyOf(undo ? original.reversed() : original));
        }
        done.forEach(move -> forget(move[0]));
        Set<Path> changed = new LinkedHashSet<>();
        for (Path[] move : done) {
            changed.add(move[0].getParent());
            changed.add(move[1].getParent());
        }
        reload(changed, gen);
        if (!done.isEmpty()) {
            revealLater(done.getLast()[1], gen);
        }
        ui.execute(() -> done.forEach(move -> host.pathMoved(move[0], move[1])));
        showErrors(problems);
    }

    /** Moves {@code source} to exactly {@code target}: a rename in the same folder, else a move keeping the name. */
    private Path relocate(Path source, Path target) throws IOException {
        if (target.getParent().equals(source.getParent())) {
            return files.rename(source, target.getFileName().toString());
        }
        if (!target.getFileName().equals(source.getFileName())) {
            throw new IOException("it was moved and renamed at once");
        }
        return files.move(source, target.getParent());
    }

    @Override
    public void onCopyRequested(List<Path> sources, Path targetDirectory) {
        List<Path> copying = topLevel(sources);
        if (copying.isEmpty()) {
            return;
        }
        int gen = generation.current();
        background.execute(() -> {
            List<String> problems = new ArrayList<>();
            Path last = null;
            for (Path source : copying) {
                try {
                    last = files.copy(source, targetDirectory);
                } catch (IOException | RuntimeException e) {
                    problems.add("Could not copy '" + source.getFileName() + "': " + e.getMessage());
                }
            }
            reload(Set.of(targetDirectory), gen);
            if (last != null) {
                revealLater(last, gen);
            }
            showErrors(problems);
        });
    }

    @Override
    public void onCopyPathRequested(List<Path> paths, boolean relative) {
        Path current = root;
        List<Path> chosen = paths.isEmpty() && current != null ? List.of(current) : paths;
        String text = chosen.stream()
                .map(path -> relative && current != null && path.startsWith(current)
                        ? (path.equals(current) ? "." : current.relativize(path).toString())
                        : path.toString())
                .collect(Collectors.joining(System.lineSeparator()));
        if (!text.isEmpty()) {
            view.copyToClipboard(text);
        }
    }

    @Override
    public void onRevealRequested(Path path) {
        background.execute(() -> {
            try {
                fileManager.reveal(path == null ? root : path);
            } catch (IOException | RuntimeException e) {
                showError("Could not open the file manager: " + e.getMessage());
            }
        });
    }

    @Override
    public void onSectionSelected(Path sectionRoot) {
        if (sections.contains(sectionRoot)) {
            activeSection = sectionRoot;
            view.showSection(sectionRoot);
        }
    }

    @Override
    public void onPackTabsToggled(boolean enabled) {
        packTabs = enabled;
        Path current = root;
        if (current == null) {
            return;
        }
        int gen = generation.current();
        background.execute(() -> load(current, gen));
    }

    @Override
    public void onRefreshRequested() {
        Path current = root;
        if (current == null) {
            return;
        }
        int gen = generation.current();
        background.execute(() -> {
            Set<Path> all = new LinkedHashSet<>(List.of(current));
            all.addAll(loaded);
            reload(all, gen);
        });
    }

    // --- background work ---

    private void onDirectoriesChanged(Set<Path> directories) {
        int gen = generation.current();
        background.execute(() -> reload(directories, gen));
    }

    private void startCreate(Path selected, boolean folder) {
        Path current = root;
        if (current == null) {
            return;
        }
        Path section = activeSection;
        Path parent = selected != null ? selected : section != null ? section : current;
        int gen = generation.current();
        background.execute(() -> {
            Path directory = Files.isDirectory(parent) ? parent : parent.getParent();
            if (directory == null || !directory.startsWith(current)) {
                return;
            }
            ensureLoaded(directory, gen);
            ui.execute(() -> {
                if (generation.isCurrent(gen)) {
                    view.startCreate(directory, folder);
                }
            });
        });
    }

    /** Lists {@code directory}, watches it and pushes its children to the view. Background thread only. */
    private void load(Path directory, int gen) {
        if (!generation.isCurrent(gen)) {
            return;
        }
        if (!Files.isDirectory(directory)) {
            forget(directory);
            return;
        }
        List<FileEntry> children;
        try {
            children = files.list(directory);
        } catch (IOException e) {
            log.debug("Cannot list {}", directory, e);
            children = List.of();
        }
        loaded.add(directory);
        if (watcher != null) {
            watcher.watch(directory);
        }
        ProjectTreeView target = view;
        List<FileEntry> result = children;
        ui.execute(() -> {
            if (generation.isCurrent(gen)) {
                target.setChildren(directory, result);
            }
        });
        if (directory.equals(root)) {
            updateSections(result, gen);
        }
    }

    /** Recomputes the sections from a listing of the project folder and pushes them if they changed. */
    private void updateSections(List<FileEntry> rootChildren, int gen) {
        Path current = root;
        List<PackFolder> packs = files.findPacks(rootChildren);
        boolean available = packs.size() >= 2;
        boolean tabs = packTabs;
        List<ProjectTreeView.Section> wanted = tabs && available
                ? packs.stream().map(pack -> new ProjectTreeView.Section(pack.path(), pack.name(), pack.kind().toString())).toList()
                : List.of(new ProjectTreeView.Section(current, displayName(current), current.toString()));
        List<Path> roots = wanted.stream().map(ProjectTreeView.Section::root).toList();
        ProjectTreeView target = view;
        if (roots.equals(sections)) {
            ui.execute(() -> {
                if (generation.isCurrent(gen)) {
                    target.setPackTabs(tabs, available);
                }
            });
            return;
        }
        sections = roots;
        Path previous = activeSection;
        Path active = previous != null && roots.contains(previous) ? previous : roots.getFirst();
        activeSection = active;
        ui.execute(() -> {
            if (generation.isCurrent(gen)) {
                target.setSections(wanted);
                target.showSection(active);
                target.setPackTabs(tabs, available);
            }
        });
        for (Path sectionRoot : roots) {
            load(sectionRoot, gen);
        }
    }

    /** The section that shows {@code path} as a row, or {@code null} if no section does. */
    private Path sectionOf(Path path) {
        Path best = null;
        for (Path sectionRoot : sections) {
            if (path.startsWith(sectionRoot) && !path.equals(sectionRoot)
                    && (best == null || sectionRoot.getNameCount() > best.getNameCount())) {
                best = sectionRoot;
            }
        }
        return best;
    }

    /** {@code name} with the extension its folder implies, unless it is a folder or already has one. */
    private static String withExtension(Path parent, String name, boolean folder) {
        return folder ? name : name.strip() + NewFileExtensions.forNewFile(parent, name);
    }

    private static String displayName(Path folder) {
        return folder.getFileName() == null ? folder.toString() : folder.getFileName().toString();
    }

    /** Re-lists the folders of {@code directories} that are shown. */
    private void reload(Set<Path> directories, int gen) {
        for (Path directory : directories) {
            if (directory != null && loaded.contains(directory)) {
                load(directory, gen);
            }
        }
    }

    /** Loads every folder from the root down to {@code directory} that is not loaded yet. */
    private void ensureLoaded(Path directory, int gen) {
        Path current = root;
        if (current == null || !directory.startsWith(current)) {
            return;
        }
        Path step = current;
        if (!loaded.contains(step)) {
            load(step, gen);
        }
        for (Path segment : current.relativize(directory)) {
            step = step.resolve(segment);
            if (!loaded.contains(step)) {
                load(step, gen);
            }
        }
    }

    private void revealLater(Path target, int gen) {
        Path section = sectionOf(target);
        if (section == null) {
            return;
        }
        if (!section.equals(activeSection)) {
            activeSection = section;
            ui.execute(() -> {
                if (generation.isCurrent(gen)) {
                    view.showSection(section);
                }
            });
        }
        Path parent = target.getParent();
        if (parent != null) {
            ensureLoaded(parent, gen);
        }
        ui.execute(() -> {
            if (generation.isCurrent(gen)) {
                view.reveal(target);
            }
        });
    }

    /** Stops tracking a folder that is gone, and everything below it. */
    private void forget(Path path) {
        loaded.removeIf(dir -> dir.startsWith(path));
    }

    private void closeWatcher() {
        if (watcher != null) {
            watcher.close();
            watcher = null;
        }
    }

    private void showError(String message) {
        ui.execute(() -> view.showError(message));
    }

    private void showErrors(List<String> problems) {
        if (!problems.isEmpty()) {
            showError(String.join("\n", problems));
        }
    }

    /** Drops the root and entries whose ancestor is also in the list. */
    private List<Path> topLevel(List<Path> paths) {
        Path current = root;
        return paths.stream()
                .filter(path -> !path.equals(current))
                .filter(path -> paths.stream().noneMatch(other -> !other.equals(path) && path.startsWith(other)))
                .distinct()
                .toList();
    }

    private static Set<Path> parents(List<Path> paths) {
        Set<Path> parents = new LinkedHashSet<>();
        for (Path path : paths) {
            if (path.getParent() != null) {
                parents.add(path.getParent());
            }
        }
        return parents;
    }
}
