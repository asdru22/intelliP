package com.asdrucorp.intellip.presenter;

import com.asdrucorp.intellip.git.GitBranch;
import com.asdrucorp.intellip.git.GitChange;
import com.asdrucorp.intellip.git.GitClient;
import com.asdrucorp.intellip.git.GitCommit;
import com.asdrucorp.intellip.git.GitStatus;
import com.asdrucorp.intellip.git.ReleaseWorkflow;
import com.asdrucorp.intellip.project.ProjectOpenedEvent;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.Executor;

/**
 * Drives the Git tool window for the open project folder: commit, push, pull, branches, and releases. A release is an
 * annotated tag pushed to the remote; the project's GitHub Actions workflow ({@link ReleaseWorkflow}) then zips the
 * packs and publishes the release with them. Git runs on one worker thread, one operation at a time.
 */
@Component
public class GitPresenter implements GitView.Listener {

    /** What the presenter needs from the rest of the IDE. */
    public interface Host {
        /** Saves every modified tab, so commits see what the editor shows. Returns false if one could not be saved. */
        boolean saveAll();

        /** Files may have changed on disk (checkout, pull, rollback): open tabs read them again. */
        void filesChanged();

        /** The working tree's changed files, or null when the project is no repository (or none is open). */
        void statusChanged(GitStatus status);

        /** The files of the open editor tabs. */
        List<Path> openFiles();

        /**
         * The text {@code file} has in the last commit, which its editor marks changed lines against; null for none
         * (not in a repository, untracked, ignored or binary). A new file added to the index has an empty base text.
         */
        void baseTextChanged(Path file, String base);
    }

    @FunctionalInterface
    private interface GitAction {
        void run(Path root) throws IOException;
    }

    private static final int HISTORY = 100;

    private final GitClient git;
    /** Opens a changed file. */
    private final Navigator navigator;
    private final Executor worker;
    private final UiExecutor ui;
    /** Progress and problems for the status bar. */
    private final StatusSink statusBar;
    private final Debouncer refreshing;

    // Touched only on the UI thread.
    private GitView view;
    private Host host;
    private Path root;
    private GitView.State state = GitView.State.NO_PROJECT;
    private GitStatus status;
    private List<String> tags = List.of();
    private String remoteUrl;
    private boolean busy;
    /** Per open file, what its base text was read for ({@link #baseKey}); files not here have no base text sent yet. */
    private final Map<Path, String> baseKeys = new HashMap<>();

    @Autowired
    public GitPresenter(GitClient git, Navigator navigator, UiExecutor ui, StatusSink statusBar,
                        @Qualifier(Workers.GIT) Executor worker) {
        this(git, navigator, worker, ui, statusBar, Debouncer.delayed(Duration.ofMillis(400), "git-refresh"));
    }

    GitPresenter(GitClient git, Navigator navigator, Executor worker, UiExecutor ui, StatusSink statusBar,
                 Debouncer refreshing) {
        this.git = git;
        this.navigator = navigator;
        this.worker = worker;
        this.ui = ui;
        this.statusBar = statusBar;
        this.refreshing = refreshing;
    }

    /** Binds the view. Must be called on the UI thread. */
    public void attach(GitView view, Host host) {
        this.view = view;
        this.host = host;
        view.setListener(this);
        refresh();
    }

    @EventListener
    public void onProjectOpened(ProjectOpenedEvent event) {
        projectOpened(event.root());
    }

    /** A folder was opened (or none, for {@code null}). Must be called on the UI thread. */
    public void projectOpened(Path folder) {
        root = folder;
        status = null;
        baseKeys.clear();
        refresh();
    }

    /** Files changed somewhere in the project: the status is read again after things settle. */
    public void refreshSoon() {
        refreshing.submit(() -> ui.execute(this::refresh));
    }

    /** Reads the repository's state into the view. Must be called on the UI thread. */
    public void refresh() {
        if (view == null) {
            return;
        }
        Path folder = root;
        if (folder == null) {
            showState(GitView.State.NO_PROJECT, "Open a folder to use Git");
            updateBaseTexts();
            return;
        }
        worker.execute(() -> {
            Snapshot snapshot = snapshot(folder);
            ui.execute(() -> {
                if (folder.equals(root)) {
                    show(snapshot);
                }
            });
        });
    }

    /** Everything the view shows, read on the worker. */
    private record Snapshot(GitView.State state, String message, GitStatus status, List<GitBranch> branches,
                            List<GitCommit> history, List<String> tags, String remoteUrl) {
    }

    private Snapshot snapshot(Path folder) {
        if (!git.available()) {
            return new Snapshot(GitView.State.NO_GIT, "Git is not installed or not on the PATH. Install it from "
                    + "git-scm.com and restart intelliP.", null, List.of(), List.of(), List.of(), null);
        }
        if (!git.isRepository(folder)) {
            return new Snapshot(GitView.State.NOT_REPOSITORY, folder.getFileName() + " is not a Git repository",
                    null, List.of(), List.of(), List.of(), null);
        }
        try {
            return new Snapshot(GitView.State.READY, null, git.status(folder), git.branches(folder),
                    git.log(folder, HISTORY), git.tags(folder), git.remoteUrl(folder).orElse(null));
        } catch (IOException e) {
            return new Snapshot(GitView.State.NOT_REPOSITORY, "Git failed: " + e.getMessage(),
                    null, List.of(), List.of(), List.of(), null);
        }
    }

    private void show(Snapshot snapshot) {
        showState(snapshot.state(), snapshot.message());
        if (snapshot.state() != GitView.State.READY) {
            updateBaseTexts();
            return;
        }
        status = snapshot.status();
        tags = snapshot.tags();
        remoteUrl = snapshot.remoteUrl();
        view.setStatus(status);
        view.setBranches(snapshot.branches());
        view.setHistory(snapshot.history());
        view.setRemote(remoteUrl);
        host.statusChanged(status);
        updateBaseTexts();
    }

    private void showState(GitView.State newState, String message) {
        state = newState;
        if (newState != GitView.State.READY) {
            boolean had = status != null;
            status = null;
            tags = List.of();
            remoteUrl = null;
            if (had || newState == GitView.State.NO_PROJECT) {
                host.statusChanged(null);
            }
        }
        view.setState(newState, message);
    }

    /**
     * Runs {@code action} on the worker, then reads the state again. Reports {@code done} in the status bar, or Git's
     * error in a dialog titled {@code title}. Files of open tabs are read again when {@code touchesFiles}.
     */
    private void run(String task, String title, boolean touchesFiles, GitAction action, Runnable done) {
        if (busy) {
            statusBar.show("Git is busy: wait until it finishes", false);
            return;
        }
        Path folder = root;
        if (folder == null) {
            return;
        }
        busy = true;
        view.setBusy(task);
        statusBar.show(task + "…", true);
        worker.execute(() -> {
            IOException failure = null;
            try {
                action.run(folder);
            } catch (IOException e) {
                failure = e;
            }
            Snapshot snapshot = snapshot(folder);
            IOException error = failure;
            ui.execute(() -> {
                busy = false;
                view.setBusy(null);
                if (touchesFiles) {
                    host.filesChanged();
                }
                if (folder.equals(root)) {
                    show(snapshot);
                }
                if (error != null) {
                    statusBar.show(title + " failed", false);
                    view.showError(title, error.getMessage());
                } else {
                    done.run();
                }
            });
        });
    }

    private boolean ready() {
        if (state == GitView.State.READY && status != null && root != null) {
            return true;
        }
        statusBar.show(switch (state) {
            case NO_PROJECT -> "Open a folder to use Git";
            case NO_GIT -> "Git is not installed or not on the PATH";
            default -> "The project is not a Git repository: Git > Initialize Repository creates one";
        }, false);
        return false;
    }

    /** The editor's tabs changed: files opened since get the text their changed lines are marked against. */
    @EventListener
    public void onOpenFilesChanged(EditorEvent.OpenFilesChanged event) {
        openFilesChanged();
    }

    public void openFilesChanged() {
        if (view != null) {
            updateBaseTexts();
        }
    }

    /**
     * Sends every open file whose base text may have changed (another head, staged or no longer untracked) the text
     * it has in the last commit, read on the worker. Must be called on the UI thread.
     */
    private void updateBaseTexts() {
        Path folder = root;
        GitStatus current = status;
        List<Path> files = host.openFiles();
        baseKeys.keySet().retainAll(files);
        Map<Path, String> paths = new HashMap<>();
        Set<Path> added = new HashSet<>();
        for (Path file : files) {
            String path = current == null ? null : relative(folder, file);
            GitChange change = path == null ? null : current.changes().stream()
                    .filter(candidate -> candidate.path().equals(path)).findFirst().orElse(null);
            String key = baseKey(current, path, change);
            if (key.equals(baseKeys.put(file, key))) {
                continue;
            }
            if (path == null || change != null && change.kind() == GitChange.Kind.UNTRACKED) {
                host.baseTextChanged(file, null);
            } else {
                paths.put(file, change != null && change.originalPath() != null ? change.originalPath() : path);
                if (change != null && change.kind() == GitChange.Kind.ADDED) {
                    added.add(file);
                }
            }
        }
        if (paths.isEmpty()) {
            return;
        }
        worker.execute(() -> {
            Map<Path, String> texts = new HashMap<>();
            paths.forEach((file, path) -> {
                String text;
                try {
                    text = git.headText(folder, path).orElse(added.contains(file) ? "" : null);
                } catch (IOException e) {
                    text = null;
                }
                texts.put(file, text);
            });
            ui.execute(() -> texts.forEach((file, text) -> {
                if (folder.equals(root) && baseKeys.containsKey(file)) {
                    host.baseTextChanged(file, text);
                }
            }));
        });
    }

    /** What a file's base text depends on: the head, and whether the file is new, untracked or renamed. */
    private static String baseKey(GitStatus status, String path, GitChange change) {
        if (path == null) {
            return "none";
        }
        String kind = change == null ? "" : switch (change.kind()) {
            case UNTRACKED -> "untracked";
            case ADDED -> "added";
            case RENAMED -> "renamed:" + change.originalPath();
            default -> "";
        };
        return status.head() + "|" + kind;
    }

    /** {@code file} relative to {@code folder} with {@code /} separators, or null when it is not inside it. */
    private static String relative(Path folder, Path file) {
        if (folder == null || !file.startsWith(folder) || file.equals(folder)) {
            return null;
        }
        return folder.relativize(file).toString().replace('\\', '/');
    }

    @Override
    public void onShown() {
        refresh();
    }

    @Override
    public void onRefresh() {
        refresh();
    }

    @Override
    public void onInitRepository() {
        if (root == null || state == GitView.State.READY) {
            return;
        }
        run("Creating repository", "Initialize Repository", false, git::init,
                () -> statusBar.show("Created a Git repository in " + root.getFileName(), false));
    }

    @Override
    public void onCommit(String message, List<GitChange> changes, boolean push) {
        if (!ready()) {
            return;
        }
        if (message == null || message.isBlank()) {
            view.showError("Commit", "Write a commit message first.");
            return;
        }
        if (changes.isEmpty() && !status.merging()) {
            view.showError("Commit", "Check the files to commit first.");
            return;
        }
        if (changes.stream().anyMatch(change -> change.kind() == GitChange.Kind.CONFLICTED)
                && !view.confirm("Commit", "Some files had merge conflicts. Commit them as they are now, conflicts "
                + "resolved?", "Commit")) {
            return;
        }
        String remote = push ? remoteToAdd("Commit and Push") : "";
        if (remote == null) {
            return;
        }
        if (!host.saveAll()) {
            view.showError("Commit", "An open file could not be saved, so it was not committed.");
            return;
        }
        List<String> paths = paths(changes);
        int count = changes.size();
        run(push ? "Committing and pushing" : "Committing", "Commit", false, folder -> {
            git.commit(folder, message.strip(), paths);
            if (push) {
                addRemote(folder, remote);
                git.push(folder);
            }
        }, () -> {
            view.clearCommitMessage();
            statusBar.show((push ? "Committed and pushed " : "Committed ") + count
                    + (count == 1 ? " file" : " files"), false);
        });
    }

    /** The paths to stage for {@code changes}: renames take their old path along, so it is committed as removed. */
    private static List<String> paths(List<GitChange> changes) {
        Set<String> paths = new LinkedHashSet<>();
        for (GitChange change : changes) {
            paths.add(change.path());
            if (change.originalPath() != null) {
                paths.add(change.originalPath());
            }
        }
        return new ArrayList<>(paths);
    }

    @Override
    public void onPush() {
        if (!ready()) {
            return;
        }
        String remote = remoteToAdd("Push");
        if (remote == null) {
            return;
        }
        run("Pushing", "Push", false, folder -> {
            addRemote(folder, remote);
            git.push(folder);
        }, () -> statusBar.show("Pushed " + status.branch(), false));
    }

    /**
     * A push needs somewhere to go: when the repository has no remote, asks for a URL to add as {@code origin}.
     * Returns null when cancelled, an empty string when there is a remote, else the URL to add ({@link #addRemote}).
     */
    private String remoteToAdd(String title) {
        if (remoteUrl != null) {
            return "";
        }
        Optional<String> url = view.askText(title, "The repository has no remote yet. Create an empty repository on "
                + "GitHub (or elsewhere) and paste its URL:", "https://github.com/");
        return url.isEmpty() || url.get().isBlank() ? null : url.get().strip();
    }

    private void addRemote(Path folder, String url) throws IOException {
        if (!url.isEmpty()) {
            git.addRemote(folder, "origin", url);
        }
    }

    @Override
    public void onPull() {
        if (!ready()) {
            return;
        }
        if (status.upstream() == null) {
            view.showError("Pull", status.branch() == null
                    ? "No branch is checked out."
                    : "The branch " + status.branch() + " has no upstream yet: push it first.");
            return;
        }
        if (!host.saveAll()) {
            view.showError("Pull", "An open file could not be saved.");
            return;
        }
        run("Pulling", "Pull", true, git::pull, () -> statusBar.show(status == null ? "Pulled"
                : status.hasConflicts() ? "Pulled with conflicts: fix the files marked in red, then commit them"
                : "Pulled " + status.upstream(), false));
    }

    @Override
    public void onFetch() {
        if (!ready()) {
            return;
        }
        run("Fetching", "Fetch", false, git::fetch, () -> statusBar.show("Fetched", false));
    }

    @Override
    public void onBranchSelected(GitBranch branch) {
        if (!ready() || branch.current()) {
            return;
        }
        if (!host.saveAll()) {
            view.showError("Checkout", "An open file could not be saved.");
            return;
        }
        run("Checking out " + branch.localName(), "Checkout", true, folder -> git.switchBranch(folder, branch),
                () -> statusBar.show("Checked out " + branch.localName(), false));
    }

    @Override
    public void onNewBranch() {
        if (!ready()) {
            return;
        }
        Optional<String> name = view.askText("New Branch", "Name of the new branch, created from "
                + Optional.ofNullable(status.branch()).orElse("the current commit") + ":", "");
        if (name.isEmpty() || name.get().isBlank()) {
            return;
        }
        String branch = name.get().strip();
        if (!host.saveAll()) {
            view.showError("New Branch", "An open file could not be saved.");
            return;
        }
        run("Creating branch " + branch, "New Branch", false, folder -> {
            if (!git.isValidRefName(branch)) {
                throw new IOException("'" + branch + "' is not a valid branch name");
            }
            git.createBranch(folder, branch);
        }, () -> statusBar.show("Created and checked out " + branch, false));
    }

    @Override
    public void onDeleteBranch(GitBranch branch) {
        if (!ready() || branch.remote() || branch.current()) {
            return;
        }
        if (!view.confirm("Delete Branch", "Delete the branch " + branch.name() + "?", "Delete")) {
            return;
        }
        run("Deleting branch " + branch.name(), "Delete Branch", false, folder -> git.deleteBranch(folder, branch.name()),
                () -> statusBar.show("Deleted branch " + branch.name(), false));
    }

    @Override
    public void onNewRelease() {
        if (!ready()) {
            return;
        }
        if (status.head() == null) {
            view.showError("New Release", "Commit something first: a release is made from the last commit.");
            return;
        }
        String remote = remoteToAdd("New Release");
        if (remote == null) {
            return;
        }
        boolean workflowMissing = !ReleaseWorkflow.exists(root);
        boolean workflowUncommitted = workflowMissing || status.changes().stream()
                .anyMatch(change -> change.path().equals(ReleaseWorkflow.PATH));
        if (workflowUncommitted && !view.confirm("New Release", "GitHub builds the release with the workflow "
                + ReleaseWorkflow.PATH + ", which is " + (workflowMissing ? "missing" : "not committed") + ". "
                + (workflowMissing ? "Add and commit" : "Commit") + " it now?", "Commit Workflow")) {
            return;
        }
        long others = status.changes().stream().filter(change -> !change.path().equals(ReleaseWorkflow.PATH)).count();
        if (others > 0 && !view.confirm("New Release", others + (others == 1 ? " file has" : " files have")
                + " changes that are not committed and will not be part of the release. Release anyway?", "Release")) {
            return;
        }
        String last = tags.isEmpty() ? null : tags.getFirst();
        Optional<GitView.Release> release = view.askRelease(ReleaseWorkflow.nextTag(tags), last);
        if (release.isEmpty()) {
            return;
        }
        String tag = release.get().tag().strip();
        String notes = release.get().notes();
        if (tags.contains(tag)) {
            view.showError("New Release", "The tag " + tag + " already exists.");
            return;
        }
        String actions = actionsUrl(remote.isEmpty() ? remoteUrl : remote);
        run("Releasing " + tag, "New Release", false, folder -> {
            if (!git.isValidRefName(tag)) {
                throw new IOException("'" + tag + "' is not a valid tag name");
            }
            addRemote(folder, remote);
            if (workflowUncommitted) {
                if (workflowMissing) {
                    ReleaseWorkflow.write(folder);
                }
                git.commit(folder, "Add release workflow", List.of(ReleaseWorkflow.PATH));
            }
            git.release(folder, tag, notes);
        }, () -> statusBar.show("Pushed tag " + tag + ": GitHub Actions zips the packs and publishes the release"
                + (actions == null ? "" : " (" + actions + ")"), false));
    }

    /** The Actions page of a GitHub remote, or null for other hosts. */
    static String actionsUrl(String remote) {
        if (remote == null) {
            return null;
        }
        String path;
        if (remote.startsWith("git@github.com:")) {
            path = remote.substring("git@github.com:".length());
        } else if (remote.startsWith("https://github.com/")) {
            path = remote.substring("https://github.com/".length());
        } else if (remote.startsWith("ssh://git@github.com/")) {
            path = remote.substring("ssh://git@github.com/".length());
        } else {
            return null;
        }
        if (path.endsWith(".git")) {
            path = path.substring(0, path.length() - 4);
        }
        return "https://github.com/" + path + "/actions";
    }

    @Override
    public void onSetUpWorkflow() {
        if (root == null) {
            statusBar.show("Open a folder first", false);
            return;
        }
        if (ReleaseWorkflow.exists(root) && !view.confirm("Release Workflow", ReleaseWorkflow.PATH
                + " exists. Replace it with intelliP's?", "Replace")) {
            return;
        }
        Path folder = root;
        worker.execute(() -> {
            IOException failure = null;
            try {
                ReleaseWorkflow.write(folder);
            } catch (IOException e) {
                failure = e;
            }
            IOException error = failure;
            ui.execute(() -> {
                if (error != null) {
                    view.showError("Release Workflow", error.getMessage());
                    return;
                }
                host.filesChanged();
                statusBar.show("Wrote " + ReleaseWorkflow.PATH + ": commit and push it, then use Git > New Release",
                        false);
                refresh();
            });
        });
    }

    @Override
    public void onOpenChange(GitChange change) {
        if (root != null && change.kind() != GitChange.Kind.DELETED) {
            navigator.open(root.resolve(change.path()));
        }
    }

    @Override
    public void onShowDiff(GitChange change) {
        if (root == null) {
            return;
        }
        Path folder = root;
        worker.execute(() -> {
            String diff;
            try {
                diff = git.diff(folder, change.path());
            } catch (IOException e) {
                diff = "Could not read the changes: " + e.getMessage();
            }
            String text = diff;
            ui.execute(() -> view.showDiff(change.path(), text.isBlank() ? "No changes" : text));
        });
    }

    @Override
    public void onRollback(List<GitChange> changes) {
        if (!ready() || changes.isEmpty()) {
            return;
        }
        List<GitChange> tracked = changes.stream().filter(change -> change.kind() != GitChange.Kind.UNTRACKED).toList();
        if (tracked.isEmpty()) {
            statusBar.show("Rollback: new files have nothing to go back to; delete them in the project tree", false);
            return;
        }
        String what = tracked.size() == 1 ? tracked.getFirst().path() : tracked.size() + " files";
        if (!view.confirm("Rollback", "Discard the changes to " + what + "? This cannot be undone.", "Rollback")) {
            return;
        }
        host.saveAll();
        List<String> paths = paths(tracked);
        run("Rolling back", "Rollback", true, folder -> git.rollback(folder, paths),
                () -> statusBar.show("Rolled back " + what, false));
    }
}
