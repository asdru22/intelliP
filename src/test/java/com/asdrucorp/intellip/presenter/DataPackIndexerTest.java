package com.asdrucorp.intellip.presenter;

import com.asdrucorp.intellip.project.DataPackScanner;
import com.asdrucorp.intellip.project.FileWatcher;
import com.asdrucorp.intellip.project.ProjectOpenedEvent;
import com.asdrucorp.intellip.project.ProjectSettingsStore;
import com.asdrucorp.intellip.project.Workspace;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;

class DataPackIndexerTest {

    /** Hand-written fake watcher: remembers what it watches and lets the test report changes. */
    static final class FakeWatchers implements FileWatcher.Factory {
        Path root;
        Consumer<Set<Path>> listener;
        final Set<Path> watched = new HashSet<>();
        int closed;

        @Override
        public FileWatcher start(Path root, Consumer<Set<Path>> changedDirectories) {
            this.root = root;
            this.listener = changedDirectories;
            watched.clear();
            return new FileWatcher() {
                @Override
                public void watch(Path directory) {
                    watched.add(directory);
                }

                @Override
                public void close() {
                    closed++;
                }
            };
        }
    }

    @TempDir
    Path temp;

    private final FakeWatchers watchers = new FakeWatchers();
    private final List<List<String>> published = new ArrayList<>();
    private final Workspace workspace = new Workspace(new ProjectSettingsStore(), () -> null,
            event -> this.indexer.onProjectOpened((ProjectOpenedEvent) event));
    private final DataPackIndexer indexer = new DataPackIndexer(new DataPackScanner(), workspace, watchers, Runnable::run,
            Runnable::run);

    {
        indexer.setListener(published::add);
    }

    private Path file(Path root, String path) throws IOException {
        Path file = root.resolve(path);
        Files.createDirectories(file.getParent());
        Files.writeString(file, "");
        return file;
    }

    @Test
    void openIndexesTheProjectAndWatchesItsDataFolders() throws IOException {
        Path project = temp.resolve("project");
        file(project, "datapack/pack.mcmeta");
        file(project, "datapack/data/my_pack/function/tick.mcfunction");

        workspace.open(project);

        assertThat(published).containsExactly(List.of("my_pack/function/tick.mcfunction"));
        assertThat(watchers.root).isEqualTo(project);
        assertThat(watchers.watched).contains(project, project.resolve("datapack/data/my_pack/function"));
    }

    @Test
    void changesOnDiskRescanAndPublishOnlyWhatChanged() throws IOException {
        Path project = temp.resolve("project");
        file(project, "datapack/pack.mcmeta");
        file(project, "datapack/data/my_pack/function/tick.mcfunction");
        workspace.open(project);

        Path folder = file(project, "datapack/data/my_pack/function/util/math.mcfunction").getParent();
        watchers.listener.accept(Set.of(folder.getParent()));
        watchers.listener.accept(Set.of(folder));

        assertThat(published).hasSize(2);
        assertThat(published.getLast()).containsExactlyInAnyOrder(
                "my_pack/function/tick.mcfunction", "my_pack/function/util/math.mcfunction");
        assertThat(watchers.watched).contains(folder);
    }

    @Test
    void resolvesLinkPathsInTheScannedPacks() throws IOException {
        Path project = temp.resolve("project");
        file(project, "datapack/pack.mcmeta");
        Path tick = file(project, "datapack/data/my_pack/function/tick.mcfunction");
        workspace.open(project);

        assertThat(workspace.resolve("my_pack/function/tick.mcfunction")).contains(tick);
        assertThat(workspace.resolve("my_pack/function/missing.mcfunction")).isEmpty();
        assertThat(workspace.resolve("../pack.mcmeta")).isEmpty();
    }

    @Test
    void openingAnotherFolderReplacesTheFilesEvenWithNone() throws IOException {
        Path project = temp.resolve("project");
        file(project, "datapack/pack.mcmeta");
        file(project, "datapack/data/my_pack/function/tick.mcfunction");
        Path empty = Files.createDirectories(temp.resolve("empty"));
        workspace.open(project);

        workspace.open(empty);

        assertThat(published).containsExactly(List.of("my_pack/function/tick.mcfunction"), List.of());
        assertThat(watchers.closed).isEqualTo(1);
        assertThat(watchers.root).isEqualTo(empty);
    }
}
