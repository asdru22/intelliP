package com.asdrucorp.intellip.project;

import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;

/** Runs {@code git init} in a separate process, using the git on the PATH unless told otherwise. */
public final class GitInitializer {

    private final String git;

    public GitInitializer() {
        this("git");
    }

    public GitInitializer(String gitExecutable) {
        this.git = gitExecutable;
    }

    public void init(Path directory) throws IOException, InterruptedException {
        Process process;
        try {
            process = new ProcessBuilder(git, "init").directory(directory.toFile()).redirectErrorStream(true).start();
        } catch (IOException e) {
            throw new IOException("could not run '" + git + "'; is Git installed and on the PATH?", e);
        }
        String output = new String(process.getInputStream().readAllBytes(), Charset.defaultCharset()).strip();
        if (!process.waitFor(30, TimeUnit.SECONDS)) {
            process.destroyForcibly();
            throw new IOException("git init timed out");
        }
        if (process.exitValue() != 0) {
            throw new IOException("git init failed: " + output);
        }
    }
}
