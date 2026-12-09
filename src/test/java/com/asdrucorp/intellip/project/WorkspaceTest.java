package com.asdrucorp.intellip.project;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class WorkspaceTest {

    @TempDir
    Path temp;

    private final List<Object> events = new ArrayList<>();
    private final Workspace workspace = new Workspace(new ProjectSettingsStore(), () -> null, events::add);

    private Path file(Path root, String path) throws IOException {
        Path file = root.resolve(path);
        Files.createDirectories(file.getParent());
        return Files.writeString(file, "");
    }

    @Test
    void openingAProjectAnswersItsRootAndTellsWhoFollowsIt() {
        Path project = temp.resolve("a/../project");

        workspace.open(project);

        Path root = temp.resolve("project").toAbsolutePath().normalize();
        assertThat(workspace.root()).contains(root);
        assertThat(events).containsExactly(new ProjectOpenedEvent(root));
    }

    @Test
    void knowsNothingBeforeAProjectOpens() {
        assertThat(workspace.root()).isEmpty();
        assertThat(workspace.dataPacks()).isEmpty();
        assertThat(workspace.settings()).isEqualTo(ProjectSettings.NONE);
        assertThat(workspace.structureRules()).isEmpty();
        assertThat(workspace.worldStructures(List.of())).isEmpty();
    }

    @Test
    void packsOfAnOlderProjectAreDropped() {
        Path first = temp.resolve("first");
        Path second = temp.resolve("second");
        workspace.open(first);
        workspace.packsScanned(first, List.of(first.resolve("datapack")), List.of());
        workspace.open(second);

        workspace.packsScanned(first, List.of(first.resolve("datapack")), List.of(first.resolve("resourcepack")));

        assertThat(workspace.dataPacks()).isEmpty();
        assertThat(workspace.resourcePacks()).isEmpty();
    }

    @Test
    void newFilesGoToThePackHoldingTheOpenFileElseTheFirst() throws IOException {
        Path project = temp.resolve("project");
        Path one = project.resolve("one");
        Path two = project.resolve("two");
        Path assets = project.resolve("resourcepack");
        workspace.open(project);
        workspace.packsScanned(project, List.of(one, two), List.of(assets));
        Path near = file(two, "data/ns/function/tick.mcfunction");

        assertThat(workspace.dataFolderFor(near)).contains(two.resolve("data"));
        assertThat(workspace.dataFolderFor(null)).contains(one.resolve("data"));
        assertThat(workspace.packFor(true, near)).contains(two);
        assertThat(workspace.packFor(false, near)).contains(assets);
    }

    @Test
    void resolvesLinkPathsInsideThePacksOnly() throws IOException {
        Path project = temp.resolve("project");
        Path pack = project.resolve("datapack");
        Path tick = file(pack, "data/ns/function/tick.mcfunction");
        file(pack, "pack.mcmeta");
        workspace.open(project);
        workspace.packsScanned(project, List.of(pack), List.of());

        assertThat(workspace.resolve("ns/function/tick.mcfunction")).contains(tick);
        assertThat(workspace.resolve("ns/function/missing.mcfunction")).isEmpty();
        assertThat(workspace.resolve("../pack.mcmeta")).isEmpty();
    }

    @Test
    void savesTheOpenProjectsSettings() throws IOException {
        Path project = Files.createDirectories(temp.resolve("project"));
        workspace.open(project);
        List<WorldStructures.Rule> rules = List.of(new WorldStructures.Rule("", "rooms", "datapack", "brt", "dungeon"));

        workspace.saveStructureRules(rules);

        assertThat(workspace.structureRules()).isEqualTo(rules);
        assertThat(new ProjectSettingsStore().structureRules(project)).isEqualTo(rules);
    }
}
