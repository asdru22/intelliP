package com.asdrucorp.intellip.project;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

class DirectoryWatcherTest {

    @TempDir
    Path dir;

    @Test
    void reportsTheFolderWhoseChildrenChanged() throws Exception {
        Path root = dir.toAbsolutePath().normalize();
        Path sub = Files.createDirectories(root.resolve("data/ns"));
        BlockingQueue<Set<Path>> changes = new LinkedBlockingQueue<>();
        try (FileWatcher watcher = DirectoryWatcher.start(root, changes::add)) {
            watcher.watch(root);
            watcher.watch(sub);

            Files.writeString(sub.resolve("tick.mcfunction"), "");
            assertThat(awaitChangeOf(changes, sub)).isTrue();

            Files.createDirectories(root.resolve("assets"));
            assertThat(awaitChangeOf(changes, root)).isTrue();
        }
    }

    private static boolean awaitChangeOf(BlockingQueue<Set<Path>> changes, Path expected) throws InterruptedException {
        long deadline = System.currentTimeMillis() + 10_000;
        while (System.currentTimeMillis() < deadline) {
            Set<Path> batch = changes.poll(deadline - System.currentTimeMillis(), TimeUnit.MILLISECONDS);
            if (batch != null && batch.contains(expected)) {
                return true;
            }
        }
        return false;
    }
}
