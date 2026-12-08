package com.asdrucorp.intellip.presenter;

import com.asdrucorp.intellip.git.GitBranch;
import com.asdrucorp.intellip.git.GitChange;
import com.asdrucorp.intellip.git.GitClient;
import com.asdrucorp.intellip.git.GitCommit;
import com.asdrucorp.intellip.git.GitStatus;
import com.asdrucorp.intellip.git.ReleaseWorkflow;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

class GitPresenterTest {

    @TempDir
    Path root;

    private final FakeGit git = new FakeGit();
    private final FakeView view = new FakeView();
    private final FakeHost host = new FakeHost();
    private GitPresenter presenter;

    @BeforeEach
    void setUp() {
        presenter = new GitPresenter(git, Runnable::run, Runnable::run, host::showStatus, Runnable::run);
        presenter.attach(view, host);
    }

    private static GitStatus status(String upstream, GitChange... changes) {
        return new GitStatus("main", "abc1234", upstream, 0, 0, List.of(changes), false);
    }

    @Test
    void sendsTheStatusAndTheCommittedTextOfOpenFiles() {
        Path tick = root.resolve("data/ns/function/tick.mcfunction");
        Path fresh = root.resolve("new.mcfunction");
        Path added = root.resolve("added.json");
        Path outside = root.resolveSibling("elsewhere.txt");
        host.openFiles.addAll(List.of(tick, fresh, added, outside));
        git.committed.put("data/ns/function/tick.mcfunction", "say hi\n");
        git.status = status(null, new GitChange("new.mcfunction", GitChange.Kind.UNTRACKED),
                new GitChange("added.json", GitChange.Kind.ADDED));

        presenter.projectOpened(root);

        assertThat(host.gitStatus).isSameAs(git.status);
        assertThat(host.baseTexts).containsEntry(tick, "say hi\n").containsEntry(fresh, null)
                .containsEntry(added, "").containsEntry(outside, null);
        assertThat(git.calls).doesNotContain("show new.mcfunction");

        // The same head: nothing is read again.
        git.calls.clear();
        presenter.onRefresh();
        assertThat(git.calls).noneMatch(call -> call.startsWith("show "));

        // A new commit: everything is.
        git.committed.put("data/ns/function/tick.mcfunction", "say hello\n");
        git.status = new GitStatus("main", "def5678", null, 0, 0, List.of(), false);
        presenter.onRefresh();
        assertThat(host.baseTexts).containsEntry(tick, "say hello\n");

        git.repository = false;
        presenter.onRefresh();
        assertThat(host.gitStatus).isNull();
        assertThat(host.baseTexts).containsEntry(tick, null);
    }

    @Test
    void showsWhyGitIsUnavailable() {
        assertThat(view.state).isEqualTo(GitView.State.NO_PROJECT);

        git.repository = false;
        presenter.projectOpened(root);
        assertThat(view.state).isEqualTo(GitView.State.NOT_REPOSITORY);

        presenter.onInitRepository();
        assertThat(git.calls).contains("init");
        assertThat(view.state).isEqualTo(GitView.State.READY);

        git.available = false;
        presenter.onRefresh();
        assertThat(view.state).isEqualTo(GitView.State.NO_GIT);
    }

    @Test
    void commitsCheckedFilesWithRenamedOriginalsAfterSaving() {
        GitChange renamed = new GitChange("new.json", GitChange.Kind.RENAMED, "old.json");
        git.status = status("origin/main", renamed, new GitChange("a.mcfunction", GitChange.Kind.MODIFIED));
        presenter.projectOpened(root);
        assertThat(view.status).isEqualTo(git.status);

        presenter.onCommit("  ", List.of(renamed), false);
        assertThat(view.errors).hasSize(1);
        assertThat(git.calls).noneMatch(call -> call.startsWith("commit"));

        presenter.onCommit("Rename", List.of(renamed), true);
        assertThat(host.saves).isEqualTo(1);
        assertThat(git.calls).contains("commit Rename [new.json, old.json]", "push");
        assertThat(view.messageCleared).isTrue();
        assertThat(view.busy).isNull();
        assertThat(host.status).isEqualTo("Committed and pushed 1 file");
    }

    @Test
    void reportsGitsErrorAndLeavesTheMessage() {
        git.status = status("origin/main", new GitChange("a", GitChange.Kind.MODIFIED));
        presenter.projectOpened(root);
        git.failure = new IOException("Author identity unknown");

        presenter.onCommit("Fix", git.status.changes(), false);

        assertThat(view.errors).containsExactly("Commit: Author identity unknown");
        assertThat(view.messageCleared).isFalse();
        assertThat(view.busy).isNull();
    }

    @Test
    void pushWithoutRemoteAsksForOne() {
        git.status = status(null);
        git.remote = null;
        presenter.projectOpened(root);

        view.answers.add("https://github.com/me/pack.git");
        presenter.onPush();

        assertThat(git.calls).containsSubsequence("addRemote origin https://github.com/me/pack.git", "push");
    }

    @Test
    void checkoutAndPullReloadOpenFiles() {
        git.status = status("origin/main");
        presenter.projectOpened(root);

        presenter.onBranchSelected(new GitBranch("origin/dev", true, false, null));
        assertThat(git.calls).contains("switch origin/dev");
        assertThat(host.reloads).isEqualTo(1);

        presenter.onPull();
        assertThat(git.calls).contains("pull");
        assertThat(host.reloads).isEqualTo(2);
    }

    @Test
    void pullWithoutUpstreamExplains() {
        git.status = status(null);
        presenter.projectOpened(root);

        presenter.onPull();

        assertThat(git.calls).doesNotContain("pull");
        assertThat(view.errors.getFirst()).contains("no upstream");
    }

    @Test
    void releaseCommitsAMissingWorkflowThenTagsTheSuggestedVersion() {
        git.status = status("origin/main");
        git.tags = List.of("v1.0.3", "v1.0.2");
        presenter.projectOpened(root);
        view.confirmations.add(true);
        view.release = new GitView.Release("v1.0.4", "Fixes");

        presenter.onNewRelease();

        assertThat(view.suggestedTag).isEqualTo("v1.0.4");
        assertThat(ReleaseWorkflow.exists(root)).isTrue();
        assertThat(git.calls).containsSubsequence("commit Add release workflow [" + ReleaseWorkflow.PATH + "]",
                "release v1.0.4 Fixes");
        assertThat(host.status).contains("Pushed tag v1.0.4", "https://github.com/me/pack/actions");
    }

    @Test
    void releaseRefusesAnExistingTag() throws IOException {
        ReleaseWorkflow.write(root);
        git.status = status("origin/main");
        git.tags = List.of("v2");
        presenter.projectOpened(root);
        view.release = new GitView.Release("v2", "");

        presenter.onNewRelease();

        assertThat(git.calls).noneMatch(call -> call.startsWith("release"));
        assertThat(view.errors.getFirst()).contains("already exists");
    }

    @Test
    void rollbackSkipsNewFilesAndAsksFirst() {
        GitChange modified = new GitChange("a.json", GitChange.Kind.MODIFIED);
        GitChange untracked = new GitChange("b.json", GitChange.Kind.UNTRACKED);
        git.status = status("origin/main", modified, untracked);
        presenter.projectOpened(root);

        view.confirmations.add(false);
        presenter.onRollback(List.of(modified, untracked));
        assertThat(git.calls).noneMatch(call -> call.startsWith("rollback"));

        view.confirmations.add(true);
        presenter.onRollback(List.of(modified, untracked));
        assertThat(git.calls).contains("rollback [a.json]");
    }

    @Test
    void setUpWorkflowWritesTheFile() throws IOException {
        presenter.projectOpened(root);
        presenter.onSetUpWorkflow();
        assertThat(Files.readString(root.resolve(ReleaseWorkflow.PATH))).isEqualTo(ReleaseWorkflow.text());
    }

    @Test
    void opensChangedFiles() {
        presenter.projectOpened(root);
        presenter.onOpenChange(new GitChange("datapack/a.json", GitChange.Kind.MODIFIED));
        presenter.onOpenChange(new GitChange("gone.json", GitChange.Kind.DELETED));
        assertThat(host.opened).containsExactly(root.resolve("datapack/a.json"));
    }

    @Test
    void actionsUrlOfGitHubRemotes() {
        assertThat(GitPresenter.actionsUrl("git@github.com:me/pack.git")).isEqualTo("https://github.com/me/pack/actions");
        assertThat(GitPresenter.actionsUrl("https://github.com/me/pack")).isEqualTo("https://github.com/me/pack/actions");
        assertThat(GitPresenter.actionsUrl("https://gitlab.com/me/pack.git")).isNull();
    }

    private static final class FakeGit implements GitClient {
        boolean available = true;
        boolean repository = true;
        GitStatus status = new GitStatus("main", "abc1234", null, 0, 0, List.of(), false);
        List<String> tags = List.of();
        String remote = "git@github.com:me/pack.git";
        IOException failure;
        final List<String> calls = new ArrayList<>();

        private void call(String call) throws IOException {
            calls.add(call);
            if (failure != null) {
                throw failure;
            }
        }

        @Override
        public boolean available() {
            return available;
        }

        @Override
        public boolean isRepository(Path root) {
            return repository;
        }

        @Override
        public void init(Path root) throws IOException {
            call("init");
            repository = true;
        }

        @Override
        public GitStatus status(Path root) {
            return status;
        }

        @Override
        public List<GitBranch> branches(Path root) {
            return List.of(new GitBranch("main", false, true, "origin/main"));
        }

        @Override
        public List<GitCommit> log(Path root, int max) {
            return List.of(new GitCommit("abc1234", "Me", "now", "Start", "HEAD -> main"));
        }

        @Override
        public List<String> tags(Path root) {
            return tags;
        }

        @Override
        public Optional<String> remote(Path root) {
            return Optional.ofNullable(remote).map(url -> "origin");
        }

        @Override
        public Optional<String> remoteUrl(Path root) {
            return Optional.ofNullable(remote);
        }

        @Override
        public void addRemote(Path root, String name, String url) throws IOException {
            call("addRemote " + name + " " + url);
            remote = url;
        }

        @Override
        public void commit(Path root, String message, List<String> paths) throws IOException {
            call("commit " + message + " " + paths);
        }

        @Override
        public void rollback(Path root, List<String> paths) throws IOException {
            call("rollback " + paths);
        }

        @Override
        public String diff(Path root, String path) {
            return "+x";
        }

        final Map<String, String> committed = new HashMap<>();

        @Override
        public Optional<String> headText(Path root, String path) {
            calls.add("show " + path);
            return Optional.ofNullable(committed.get(path));
        }

        @Override
        public void push(Path root) throws IOException {
            call("push");
        }

        @Override
        public void pull(Path root) throws IOException {
            call("pull");
        }

        @Override
        public void fetch(Path root) throws IOException {
            call("fetch");
        }

        @Override
        public void switchBranch(Path root, GitBranch branch) throws IOException {
            call("switch " + branch.name());
        }

        @Override
        public void createBranch(Path root, String name) throws IOException {
            call("branch " + name);
        }

        @Override
        public void deleteBranch(Path root, String name) throws IOException {
            call("delete " + name);
        }

        @Override
        public void release(Path root, String tag, String message) throws IOException {
            call("release " + tag + " " + message);
        }

        @Override
        public boolean isValidRefName(String name) {
            return !name.contains(" ");
        }
    }

    private static final class FakeView implements GitView {
        State state;
        GitStatus status;
        String busy;
        boolean messageCleared;
        final List<String> errors = new ArrayList<>();
        final Deque<String> answers = new ArrayDeque<>();
        final Deque<Boolean> confirmations = new ArrayDeque<>();
        Release release;
        String suggestedTag;

        @Override
        public void setListener(Listener listener) {
        }

        @Override
        public void setState(State newState, String message) {
            state = newState;
        }

        @Override
        public void setStatus(GitStatus newStatus) {
            status = newStatus;
        }

        @Override
        public void setBranches(List<GitBranch> branches) {
        }

        @Override
        public void setHistory(List<GitCommit> commits) {
        }

        @Override
        public void setRemote(String url) {
        }

        @Override
        public void setBusy(String task) {
            busy = task;
        }

        @Override
        public void clearCommitMessage() {
            messageCleared = true;
        }

        @Override
        public Optional<String> askText(String title, String message, String initial) {
            return Optional.ofNullable(answers.poll());
        }

        @Override
        public Optional<Release> askRelease(String suggested, String lastTag) {
            suggestedTag = suggested;
            return Optional.ofNullable(release);
        }

        @Override
        public boolean confirm(String title, String message, String confirmLabel) {
            Boolean answer = confirmations.poll();
            return answer != null && answer;
        }

        @Override
        public void showError(String title, String message) {
            errors.add(title + ": " + message);
        }

        @Override
        public void showDiff(String title, String diff) {
        }
    }

    private static final class FakeHost implements GitPresenter.Host {
        int saves;
        int reloads;
        String status;
        final List<Path> opened = new ArrayList<>();

        @Override
        public boolean saveAll() {
            saves++;
            return true;
        }

        @Override
        public void filesChanged() {
            reloads++;
        }

        @Override
        public void openFile(Path file) {
            opened.add(file);
        }

        /** The status bar sink: keeps the last message. */
        void showStatus(String message, boolean busy) {
            status = message;
        }

        GitStatus gitStatus;
        final List<Path> openFiles = new ArrayList<>();
        final Map<Path, String> baseTexts = new HashMap<>();

        @Override
        public void statusChanged(GitStatus status) {
            gitStatus = status;
        }

        @Override
        public List<Path> openFiles() {
            return openFiles;
        }

        @Override
        public void baseTextChanged(Path file, String base) {
            baseTexts.put(file, base);
        }
    }
}
