package com.asdrucorp.intellip.project;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ProjectFilesTest {

    @TempDir
    Path dir;

    private final ProjectFiles files = new ProjectFiles(List.of(".git"));

    @Test
    void listsFoldersFirstInNaturalOrderWithoutExcludedNames() throws IOException {
        Files.createDirectories(dir.resolve("zeta"));
        Files.createDirectories(dir.resolve("Alpha"));
        Files.createDirectories(dir.resolve(".git"));
        Files.writeString(dir.resolve("file10.txt"), "");
        Files.writeString(dir.resolve("file2.txt"), "");
        Files.writeString(dir.resolve("b.json"), "");

        assertThat(files.list(dir)).extracting(FileEntry::name, FileEntry::directory).containsExactly(
                org.assertj.core.groups.Tuple.tuple("Alpha", true),
                org.assertj.core.groups.Tuple.tuple("zeta", true),
                org.assertj.core.groups.Tuple.tuple("b.json", false),
                org.assertj.core.groups.Tuple.tuple("file2.txt", false),
                org.assertj.core.groups.Tuple.tuple("file10.txt", false));
    }

    @Test
    void createsAFile() throws IOException {
        Path created = files.create(dir, "load.mcfunction", false);
        assertThat(created).isEqualTo(dir.resolve("load.mcfunction")).isRegularFile();
    }

    @Test
    void separatorsCreateFoldersOnTheWay() throws IOException {
        Path created = files.create(dir, "data/ns/function/tick.mcfunction", false);
        assertThat(created).isEqualTo(dir.resolve("data/ns/function/tick.mcfunction")).isRegularFile();
        assertThat(files.create(dir, "data\\ns\\tags", true)).isDirectory();
    }

    @Test
    void aTrailingSlashCreatesAFolder() throws IOException {
        Path created = files.create(dir, "loot_table/", false);
        assertThat(created).isEqualTo(dir.resolve("loot_table")).isDirectory();
        assertThat(files.create(dir, "a/b/c/", false)).isDirectory();
    }

    @Test
    void rejectsBadNames() throws IOException {
        Files.writeString(dir.resolve("taken.txt"), "");
        assertThat(files.validateNew(dir, "   ")).contains("must be provided");
        assertThat(files.validateNew(dir, "taken.txt")).contains("already exists");
        assertThat(files.validateNew(dir, "taken.txt/inner")).contains("is a file");
        assertThat(files.validateNew(dir, "what?.txt")).contains("'?'");
        assertThat(files.validateNew(dir, "con.txt")).contains("reserved");
        assertThat(files.validateNew(dir, "dot.")).contains("period");
        assertThat(files.validateNew(dir, "../escape")).contains("not a valid");
        assertThat(files.validateNew(dir, "fine/new.json")).isNull();
        assertThatThrownBy(() -> files.create(dir, "taken.txt", false)).isInstanceOf(IOException.class);
    }

    @Test
    void renames() throws IOException {
        Path file = Files.writeString(dir.resolve("old.mcfunction"), "say hi");
        Files.writeString(dir.resolve("other.mcfunction"), "");

        assertThat(files.validateRename(file, "old.mcfunction")).isNull();
        assertThat(files.validateRename(file, "other.mcfunction")).contains("already exists");

        Path renamed = files.rename(file, "new.mcfunction");
        assertThat(renamed).hasContent("say hi");
        assertThat(file).doesNotExist();
    }

    @Test
    void renamesOnlyTheCase() throws IOException {
        Path file = Files.writeString(dir.resolve("Tick.mcfunction"), "");
        Path renamed = files.rename(file, "tick.mcfunction");
        try (var children = Files.list(dir)) {
            assertThat(children.map(p -> p.getFileName().toString())).containsExactly("tick.mcfunction");
        }
        assertThat(renamed.getFileName().toString()).isEqualTo("tick.mcfunction");
    }

    @Test
    void movesIntoAFolderButNotIntoItself() throws IOException {
        Path folder = Files.createDirectories(dir.resolve("folder/sub"));
        Path file = Files.writeString(dir.resolve("a.txt"), "x");

        assertThat(files.move(file, folder)).isEqualTo(folder.resolve("a.txt")).hasContent("x");
        assertThatThrownBy(() -> files.move(dir.resolve("folder"), folder)).hasMessageContaining("into itself");
        Files.writeString(dir.resolve("a.txt"), "again");
        assertThatThrownBy(() -> files.move(dir.resolve("a.txt"), folder)).hasMessageContaining("already exists");
    }

    @Test
    void copiesWithFreeNames() throws IOException {
        Path file = Files.writeString(dir.resolve("a.json"), "{}");
        Path folder = Files.createDirectories(dir.resolve("pack/data"));
        Files.writeString(folder.resolve("x.txt"), "");

        assertThat(files.copy(file, dir)).isEqualTo(dir.resolve("a copy.json"));
        assertThat(files.copy(file, dir)).isEqualTo(dir.resolve("a copy 2.json"));
        assertThat(files.copy(dir.resolve("pack"), dir)).isEqualTo(dir.resolve("pack copy"));
        assertThat(dir.resolve("pack copy/data/x.txt")).exists();
    }

    @Test
    void deletesFoldersRecursively() throws IOException {
        Path folder = Files.createDirectories(dir.resolve("a/b"));
        Files.writeString(folder.resolve("c.txt"), "");
        files.delete(dir.resolve("a"));
        assertThat(dir.resolve("a")).doesNotExist();
    }

    @Test
    @EnabledOnOs(OS.WINDOWS)
    void deletingAFolderLeavesJunctionTargetsAlone() throws Exception {
        Path outside = Files.createDirectories(dir.resolve("outside"));
        Path precious = Files.writeString(outside.resolve("level.dat"), "world");
        Path project = Files.createDirectories(dir.resolve("project"));
        Process mklink = new ProcessBuilder("cmd", "/c", "mklink", "/J",
                project.resolve("link").toString(), outside.toString()).redirectErrorStream(true).start();
        assertThat(mklink.waitFor(10, TimeUnit.SECONDS)).isTrue();
        assertThat(project.resolve("link/level.dat")).exists();

        files.delete(project);

        assertThat(project).doesNotExist();
        assertThat(precious).hasContent("world");
    }

    @Test
    void naturalOrder() {
        assertThat(ProjectFiles.compareNatural("a2", "a10")).isNegative();
        assertThat(ProjectFiles.compareNatural("B", "a")).isPositive();
        assertThat(ProjectFiles.compareNatural("a01", "a1")).isNotZero();
    }
}
