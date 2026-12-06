package com.asdrucorp.intellip.git;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;

/**
 * {@link GitClient} running the {@code git} executable, one process per call, like {@code GitInitializer}. Git never
 * prompts on a terminal ({@code GIT_TERMINAL_PROMPT=0}); credentials come from the user's credential helper, which on
 * Windows opens its own sign-in window. Paths go through stdin ({@code --pathspec-from-file}) so no command line gets
 * too long, and commit messages through a file so no quoting can break them.
 */
public final class CliGit implements GitClient {

    private static final Duration LOCAL = Duration.ofMinutes(1);
    private static final Duration NETWORK = Duration.ofMinutes(10);

    private final String git;
    private volatile Boolean available;

    public CliGit() {
        this("git");
    }

    public CliGit(String gitExecutable) {
        this.git = gitExecutable;
    }

    /** What a git process printed and how it ended. */
    record Result(int exit, String out, String err) {
        boolean ok() {
            return exit == 0;
        }

        /** Git's message, for an exception: errors go to stderr, but some commands explain on stdout. */
        String message() {
            String text = err.isBlank() ? out : err;
            return text.strip().lines()
                    .map(line -> line.startsWith("error: ") || line.startsWith("fatal: ") ? line.substring(line.indexOf(' ') + 1) : line)
                    .filter(line -> !line.startsWith("hint: "))
                    .reduce((a, b) -> a + "\n" + b).orElse("git exited with " + exit);
        }
    }

    @Override
    public boolean available() {
        Boolean known = available;
        if (known == null) {
            try {
                known = run(null, LOCAL, null, "--version").ok();
            } catch (IOException e) {
                known = false;
            }
            available = known;
        }
        return known;
    }

    @Override
    public boolean isRepository(Path root) {
        try {
            Result result = run(root, LOCAL, null, "rev-parse", "--show-toplevel");
            return result.ok() && Files.isSameFile(Path.of(result.out().strip()), root);
        } catch (IOException e) {
            return false;
        }
    }

    @Override
    public void init(Path root) throws IOException {
        check(run(root, LOCAL, null, "init"));
    }

    @Override
    public GitStatus status(Path root) throws IOException {
        Result result = check(run(root, LOCAL, null, "status", "--porcelain=v2", "--branch", "-z", "--untracked-files=all"));
        return GitStatus.parse(result.out()).withMerging(merging(root));
    }

    private boolean merging(Path root) throws IOException {
        return run(root, LOCAL, null, "rev-parse", "-q", "--verify", "MERGE_HEAD").ok();
    }

    @Override
    public List<GitBranch> branches(Path root) throws IOException {
        Result result = check(run(root, LOCAL, null, "for-each-ref",
                "--format=%(refname)%00%(HEAD)%00%(upstream:short)", "refs/heads", "refs/remotes"));
        List<GitBranch> local = new ArrayList<>();
        List<GitBranch> remote = new ArrayList<>();
        for (String line : result.out().split("\n")) {
            String[] fields = line.split("\0", -1);
            if (fields.length < 3) {
                continue;
            }
            String ref = fields[0];
            if (ref.startsWith("refs/heads/")) {
                local.add(new GitBranch(ref.substring("refs/heads/".length()), false, fields[1].equals("*"),
                        fields[2].isEmpty() ? null : fields[2]));
            } else if (ref.startsWith("refs/remotes/") && !ref.endsWith("/HEAD")) {
                remote.add(new GitBranch(ref.substring("refs/remotes/".length()), true, false, null));
            }
        }
        local.addAll(remote);
        return local;
    }

    @Override
    public List<GitCommit> log(Path root, int max) throws IOException {
        Result result = run(root, LOCAL, null, "log", "-n", Integer.toString(max), "--format=%h%x00%an%x00%ar%x00%s%x00%D%x1e");
        if (!result.ok()) {
            return List.of(); // no commit yet
        }
        List<GitCommit> commits = new ArrayList<>();
        for (String record : result.out().split("\u001e")) {
            String[] fields = record.strip().split("\0", -1);
            if (fields.length >= 5) {
                commits.add(new GitCommit(fields[0], fields[1], fields[2], fields[3], fields[4]));
            }
        }
        return commits;
    }

    @Override
    public List<String> tags(Path root) throws IOException {
        return lines(check(run(root, LOCAL, null, "tag", "--sort=-v:refname")).out());
    }

    @Override
    public Optional<String> remote(Path root) throws IOException {
        List<String> remotes = lines(check(run(root, LOCAL, null, "remote")).out());
        return remotes.contains("origin") ? Optional.of("origin") : remotes.stream().findFirst();
    }

    @Override
    public Optional<String> remoteUrl(Path root) throws IOException {
        Optional<String> remote = remote(root);
        if (remote.isEmpty()) {
            return Optional.empty();
        }
        Result result = run(root, LOCAL, null, "remote", "get-url", remote.get());
        return result.ok() ? Optional.of(result.out().strip()) : Optional.empty();
    }

    @Override
    public void addRemote(Path root, String name, String url) throws IOException {
        check(run(root, LOCAL, null, "remote", "add", name, url));
    }

    @Override
    public void commit(Path root, String message, List<String> paths) throws IOException {
        if (paths.isEmpty()) {
            throw new IOException("Select at least one file to commit");
        }
        check(run(root, LOCAL, pathspec(paths), "add", "-A", "--pathspec-from-file=-", "--pathspec-file-nul"));
        Path messageFile = Files.createTempFile("intellip-commit", ".txt");
        try {
            Files.writeString(messageFile, message);
            if (merging(root)) {
                check(run(root, LOCAL, null, "commit", "-F", messageFile.toString()));
            } else {
                check(run(root, LOCAL, pathspec(paths), "commit", "-F", messageFile.toString(),
                        "--pathspec-from-file=-", "--pathspec-file-nul"));
            }
        } finally {
            Files.deleteIfExists(messageFile);
        }
    }

    @Override
    public void rollback(Path root, List<String> paths) throws IOException {
        Set<String> inHead = new HashSet<>();
        Result tree = run(root, LOCAL, null, "ls-tree", "-r", "--name-only", "-z", "HEAD");
        if (tree.ok()) {
            inHead.addAll(List.of(tree.out().split("\0")));
        }
        List<String> restore = paths.stream().filter(inHead::contains).toList();
        List<String> staged = new ArrayList<>(lines(check(run(root, LOCAL, null, "diff", "--cached", "--name-only")).out()));
        staged.removeIf(path -> !paths.contains(path) || inHead.contains(path));
        if (!restore.isEmpty()) {
            check(run(root, LOCAL, pathspec(restore), "restore", "--source=HEAD", "--staged", "--worktree",
                    "--pathspec-from-file=-", "--pathspec-file-nul"));
        }
        if (!staged.isEmpty()) {
            // Added but never committed: only taken out of the index, the file stays.
            check(run(root, LOCAL, pathspec(staged), "rm", "--cached", "-q", "--pathspec-from-file=-", "--pathspec-file-nul"));
        }
    }

    @Override
    public String diff(Path root, String path) throws IOException {
        boolean inHead = run(root, LOCAL, null, "cat-file", "-e", "HEAD:" + path).ok();
        if (inHead) {
            return check(run(root, LOCAL, null, "diff", "--no-color", "HEAD", "--", path)).out();
        }
        Path file = root.resolve(path);
        if (!Files.isRegularFile(file)) {
            return "";
        }
        byte[] bytes = Files.readAllBytes(file);
        for (byte b : bytes) {
            if (b == 0) {
                return "new binary file " + path + "\n";
            }
        }
        StringBuilder diff = new StringBuilder("new file ").append(path).append('\n');
        new String(bytes, StandardCharsets.UTF_8).lines().forEach(line -> diff.append('+').append(line).append('\n'));
        return diff.toString();
    }

    @Override
    public Optional<String> headText(Path root, String path) throws IOException {
        Result result = run(root, LOCAL, null, "cat-file", "-p", "HEAD:" + path);
        if (!result.ok() || result.out().indexOf('\0') >= 0) {
            return Optional.empty();
        }
        return Optional.of(result.out().replace("\r\n", "\n"));
    }

    @Override
    public void push(Path root) throws IOException {
        GitStatus status = status(root);
        if (status.branch() == null) {
            throw new IOException("Cannot push: no branch is checked out");
        }
        if (status.upstream() != null) {
            check(run(root, NETWORK, null, "push"));
            return;
        }
        String remote = remote(root).orElseThrow(() -> new IOException("The repository has no remote to push to"));
        check(run(root, NETWORK, null, "push", "-u", remote, "HEAD"));
    }

    @Override
    public void pull(Path root) throws IOException {
        check(run(root, NETWORK, null, "pull", "--no-rebase", "--no-edit"));
    }

    @Override
    public void fetch(Path root) throws IOException {
        check(run(root, NETWORK, null, "fetch", "--all", "--prune"));
    }

    @Override
    public void switchBranch(Path root, GitBranch branch) throws IOException {
        if (!branch.remote()) {
            check(run(root, LOCAL, null, "switch", branch.name()));
            return;
        }
        boolean localExists = branches(root).stream()
                .anyMatch(other -> !other.remote() && other.name().equals(branch.localName()));
        check(localExists
                ? run(root, LOCAL, null, "switch", branch.localName())
                : run(root, LOCAL, null, "switch", "--track", branch.name()));
    }

    @Override
    public void createBranch(Path root, String name) throws IOException {
        check(run(root, LOCAL, null, "switch", "-c", name));
    }

    @Override
    public void deleteBranch(Path root, String name) throws IOException {
        check(run(root, LOCAL, null, "branch", "-d", name));
    }

    @Override
    public void release(Path root, String tag, String message) throws IOException {
        String remote = remote(root).orElseThrow(() -> new IOException("The repository has no remote to push the tag to"));
        Path messageFile = Files.createTempFile("intellip-tag", ".txt");
        try {
            Files.writeString(messageFile, message.isBlank() ? tag : message);
            check(run(root, LOCAL, null, "tag", "-a", tag, "-F", messageFile.toString()));
        } finally {
            Files.deleteIfExists(messageFile);
        }
        Result pushed = run(root, NETWORK, null, "push", remote, "refs/tags/" + tag);
        if (!pushed.ok()) {
            // So the release can be tried again under the same name.
            run(root, LOCAL, null, "tag", "-d", tag);
            check(pushed);
        }
    }

    @Override
    public boolean isValidRefName(String name) {
        if (name == null || name.isBlank() || name.startsWith("-")) {
            return false;
        }
        try {
            return run(null, LOCAL, null, "check-ref-format", "refs/heads/" + name).ok();
        } catch (IOException e) {
            return false;
        }
    }

    private static String pathspec(Collection<String> paths) {
        return String.join("\0", paths);
    }

    private static List<String> lines(String text) {
        return text.lines().map(String::strip).filter(line -> !line.isEmpty()).toList();
    }

    private static Result check(Result result) throws IOException {
        if (!result.ok()) {
            throw new IOException(result.message());
        }
        return result;
    }

    Result run(Path directory, Duration timeout, String stdin, String... args) throws IOException {
        List<String> command = new ArrayList<>();
        command.add(git);
        command.addAll(List.of("-c", "core.quotepath=false", "-c", "color.ui=false", "-c", "i18n.logOutputEncoding=UTF-8"));
        command.addAll(List.of(args));
        ProcessBuilder builder = new ProcessBuilder(command);
        if (directory != null) {
            builder.directory(directory.toFile());
        }
        Map<String, String> env = builder.environment();
        env.put("GIT_TERMINAL_PROMPT", "0");
        env.put("GIT_OPTIONAL_LOCKS", "0");
        env.put("GIT_EDITOR", "true");
        Process process;
        try {
            process = builder.start();
        } catch (IOException e) {
            throw new IOException("could not run '" + git + "'; is Git installed and on the PATH?", e);
        }
        CompletableFuture<String> out = drain(process.getInputStream());
        CompletableFuture<String> err = drain(process.getErrorStream());
        try (OutputStream in = process.getOutputStream()) {
            if (stdin != null) {
                in.write(stdin.getBytes(StandardCharsets.UTF_8));
            }
        }
        try {
            if (!process.waitFor(timeout.toMillis(), TimeUnit.MILLISECONDS)) {
                process.destroyForcibly();
                throw new IOException("git " + args[0] + " timed out");
            }
            return new Result(process.exitValue(), out.get(), err.get());
        } catch (InterruptedException e) {
            process.destroyForcibly();
            Thread.currentThread().interrupt();
            throw new IOException("git " + args[0] + " was interrupted", e);
        } catch (ExecutionException e) {
            throw new IOException("could not read git's output", e.getCause());
        }
    }

    private static CompletableFuture<String> drain(InputStream stream) {
        CompletableFuture<String> result = new CompletableFuture<>();
        Thread.ofVirtual().start(() -> {
            try (stream) {
                result.complete(new String(stream.readAllBytes(), StandardCharsets.UTF_8));
            } catch (IOException e) {
                result.completeExceptionally(e);
            }
        });
        return result;
    }
}
