package com.asdrucorp.intellip.git;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/** Runs the real {@code git} on repositories in a temporary folder; the "remote" is a bare repository next to it. */
class CliGitTest {

    private static final Duration TIMEOUT = Duration.ofMinutes(1);

    @TempDir
    Path temp;

    private final CliGit git = new CliGit();
    private Path root;

    @BeforeEach
    void setUp() throws IOException {
        assumeTrue(git.available(), "git is not installed");
        root = Files.createDirectories(temp.resolve("project"));
        assertThat(git.isRepository(root)).isFalse();
        git.init(root);
        configure(root);
    }

    private void configure(Path repository) throws IOException {
        git.run(repository, TIMEOUT, null, "config", "user.name", "Tester");
        git.run(repository, TIMEOUT, null, "config", "user.email", "tester@example.com");
        git.run(repository, TIMEOUT, null, "config", "commit.gpgsign", "false");
        git.run(repository, TIMEOUT, null, "config", "tag.gpgsign", "false");
    }

    private void write(String path, String text) throws IOException {
        Path file = root.resolve(path);
        Files.createDirectories(file.getParent());
        Files.writeString(file, text);
    }

    @Test
    void commitsOnlyTheChosenFiles() throws IOException {
        assertThat(git.isRepository(root)).isTrue();
        assertThat(git.isRepository(Files.createDirectories(root.resolve("sub")))).isFalse();
        write("datapack/pack.mcmeta", "{}");
        write("datapack/data/ns/function/load.mcfunction", "say hi\n");
        write("notes.txt", "draft");

        GitStatus fresh = git.status(root);
        assertThat(fresh.head()).isNull();
        assertThat(fresh.changes()).extracting(GitChange::kind).containsOnly(GitChange.Kind.UNTRACKED);
        assertThat(git.log(root, 10)).isEmpty();

        git.commit(root, """
                First

                With "quotes" and a second paragraph""", List.of("datapack/pack.mcmeta",
                "datapack/data/ns/function/load.mcfunction"));

        GitStatus status = git.status(root);
        assertThat(status.head()).isNotNull();
        assertThat(status.changes()).containsExactly(new GitChange("notes.txt", GitChange.Kind.UNTRACKED));
        List<GitCommit> log = git.log(root, 10);
        assertThat(log).hasSize(1);
        assertThat(log.getFirst().subject()).isEqualTo("First");
        assertThat(log.getFirst().author()).isEqualTo("Tester");
    }

    @Test
    void commitsDeletionsAndRenamesAndRollsBack() throws IOException {
        write("a.json", "{}");
        write("b.json", "{\"x\": 1}");
        write("c.json", "[]");
        git.commit(root, "Start", List.of("a.json", "b.json", "c.json"));

        Files.delete(root.resolve("a.json"));
        Files.move(root.resolve("c.json"), root.resolve("d.json"));
        write("b.json", "{\"x\": 2}");
        assertThat(git.diff(root, "b.json")).contains("-{\"x\": 1}", "+{\"x\": 2}");
        write("new.json", "{\n}");
        assertThat(git.diff(root, "new.json")).contains("+{", "+}");

        git.commit(root, "Delete and rename", List.of("a.json", "c.json", "d.json"));
        assertThat(git.status(root).changes()).containsExactly(
                new GitChange("b.json", GitChange.Kind.MODIFIED),
                new GitChange("new.json", GitChange.Kind.UNTRACKED));

        git.rollback(root, List.of("b.json"));
        assertThat(Files.readString(root.resolve("b.json"))).isEqualTo("{\"x\": 1}");
        assertThat(git.status(root).changes()).containsExactly(new GitChange("new.json", GitChange.Kind.UNTRACKED));
    }

    @Test
    void readsTheCommittedTextOfAFile() throws IOException {
        write("a.mcfunction", "say one\r\nsay two\n");
        assertThat(git.headText(root, "a.mcfunction")).isEmpty();
        git.commit(root, "Start", List.of("a.mcfunction"));
        write("a.mcfunction", "changed");

        assertThat(git.headText(root, "a.mcfunction")).contains("say one\nsay two\n");
        assertThat(git.headText(root, "missing.json")).isEmpty();
    }

    @Test
    void createsSwitchesAndDeletesBranches() throws IOException {
        write("a.txt", "a");
        git.commit(root, "Start", List.of("a.txt"));
        String main = git.status(root).branch();

        git.createBranch(root, "feature/x");
        assertThat(git.status(root).branch()).isEqualTo("feature/x");
        assertThat(git.branches(root)).extracting(GitBranch::name).containsExactly("feature/x", main);

        git.switchBranch(root, new GitBranch(main, false, false, null));
        git.deleteBranch(root, "feature/x");
        assertThat(git.branches(root)).extracting(GitBranch::name).containsExactly(main);

        assertThat(git.isValidRefName("feature/ok-1")).isTrue();
        assertThat(git.isValidRefName("bad name")).isFalse();
        assertThat(git.isValidRefName("a..b")).isFalse();
    }

    @Test
    void pushesPullsAndReleasesThroughARemote() throws IOException {
        Path remote = temp.resolve("remote.git");
        git.run(temp, TIMEOUT, null, "init", "--bare", remote.toString());
        write("pack.mcmeta", "{}");
        git.commit(root, "Start", List.of("pack.mcmeta"));
        assertThatThrownBy(() -> git.push(root)).hasMessageContaining("no remote");

        git.addRemote(root, "origin", remote.toString());
        assertThat(git.remote(root)).contains("origin");
        assertThat(git.remoteUrl(root)).contains(remote.toString());
        git.push(root);
        GitStatus pushed = git.status(root);
        assertThat(pushed.upstream()).isEqualTo("origin/" + pushed.branch());

        // A second clone pushes a commit; the first pulls it.
        Path other = temp.resolve("other");
        git.run(temp, TIMEOUT, null, "clone", remote.toString(), other.toString());
        configure(other);
        Files.writeString(other.resolve("pack.mcmeta"), "{\"pack\": {}}");
        git.commit(other, "Change", List.of("pack.mcmeta"));
        git.push(other);
        git.fetch(root);
        assertThat(git.status(root).behind()).isEqualTo(1);
        git.pull(root);
        assertThat(Files.readString(root.resolve("pack.mcmeta"))).isEqualTo("{\"pack\": {}}");

        git.release(root, "v1.0.0", "First release");
        assertThat(git.tags(root)).containsExactly("v1.0.0");
        CliGit.Result remoteTags = git.run(remote, TIMEOUT, null, "tag", "-n1");
        assertThat(remoteTags.out()).contains("v1.0.0", "First release");
    }
}
