package com.asdrucorp.intellip.project;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class WorldStructuresTest {

    @TempDir
    Path folder;

    private Path world;
    private Path project;
    private Path datapack;

    private Path save(String namespace, String generatedFolder, String path, String content) throws IOException {
        Path file = world.resolve("generated").resolve(namespace).resolve(generatedFolder).resolve(path + ".nbt");
        Files.createDirectories(file.getParent());
        Files.writeString(file, content);
        return file;
    }

    private WorldStructures.Setup setup(WorldStructures.Rule... rules) throws IOException {
        world = world == null ? folder.resolve("saves/Test") : world;
        project = folder.resolve("project");
        datapack = project.resolve("datapack");
        Files.createDirectories(datapack.resolve("data"));
        return new WorldStructures.Setup(world, project, List.of(datapack), "structure", List.of(rules));
    }

    @Test
    void listsStructuresOfEveryNamespaceAndBothFolderNames() throws IOException {
        world = folder.resolve("saves/Test");
        save("brt", "structures", "rooms/hall", "a");
        save("minecraft", "structure", "tower", "b");
        Files.writeString(world.resolve("generated/brt/structures/notes.txt"), "x");

        assertThat(WorldStructures.list(world)).extracting(WorldStructures.Structure::id)
                .containsExactly("brt:rooms/hall", "minecraft:tower");
        assertThat(WorldStructures.list(folder.resolve("nowhere"))).isEmpty();
    }

    @Test
    void withoutRulesEveryStructureKeepsItsIdInTheFirstDataPack() throws IOException {
        world = folder.resolve("saves/Test");
        save("brt", "structures", "rooms/hall", "a");
        WorldStructures.Setup setup = setup();

        assertThat(setup.plan()).singleElement().satisfies(copy -> {
            assertThat(copy.target()).isEqualTo(datapack.resolve("data/brt/structure/rooms/hall.nbt"));
            assertThat(copy.status()).isEqualTo(WorldStructures.Status.NEW);
        });
    }

    @Test
    void firstMatchingRuleDecidesPackNamespaceAndFolder() throws IOException {
        world = folder.resolve("saves/Test");
        save("test", "structures", "rooms/hall", "a");
        save("test", "structures", "trees/oak", "b");
        save("other", "structures", "x", "c");
        WorldStructures.Setup setup = setup(
                new WorldStructures.Rule("test", "rooms", "packs/dungeon", "brt", "dungeon/rooms"),
                new WorldStructures.Rule("test", "", "", "brt", "nature"));

        assertThat(setup.plan()).extracting(WorldStructures.Copy::target).containsExactly(
                null,
                project.resolve("packs/dungeon/data/brt/structure/dungeon/rooms/hall.nbt"),
                datapack.resolve("data/brt/structure/nature/trees/oak.nbt"));
        assertThat(setup.plan().getFirst().status()).isEqualTo(WorldStructures.Status.NO_RULE);
    }

    @Test
    void sourceFolderMatchesWholeFoldersOnly() {
        WorldStructures.Rule rule = new WorldStructures.Rule("", "/room/", "", "", "");
        assertThat(rule.sourceFolder()).isEqualTo("room");
        assertThat(rule.matches(new WorldStructures.Structure("a", "room/x", null))).isTrue();
        assertThat(rule.matches(new WorldStructures.Structure("a", "rooms/x", null))).isFalse();
        assertThat(rule.matches(new WorldStructures.Structure("a", "room", null))).isFalse();
    }

    @Test
    void rulesWithBadNamesOrPacksOutsideTheProjectHaveProblems() {
        assertThat(new WorldStructures.Rule("Bad", "", "", "", "").problem()).isPresent();
        assertThat(new WorldStructures.Rule("", "", "", "", "a/../b").problem()).isPresent();
        assertThat(new WorldStructures.Rule("", "", "../elsewhere", "", "").problem()).isPresent();
        assertThat(new WorldStructures.Rule("", "", "/abs", "", "").problem()).isPresent();
        assertThat(new WorldStructures.Rule("ns", "a/b", "datapack", "brt", "c").problem()).isEmpty();
    }

    @Test
    void copyingWritesTheFileAndMakesItUpToDate() throws IOException {
        world = folder.resolve("saves/Test");
        save("brt", "structures", "hall", "first");
        WorldStructures.Setup setup = setup();
        WorldStructures.copy(setup.plan().getFirst());

        Path target = datapack.resolve("data/brt/structure/hall.nbt");
        assertThat(target).hasContent("first");
        assertThat(setup.onto(target)).get().extracting(WorldStructures.Copy::status)
                .isEqualTo(WorldStructures.Status.UP_TO_DATE);

        save("brt", "structures", "hall", "second");
        assertThat(setup.plan().getFirst().status()).isEqualTo(WorldStructures.Status.CHANGED);
        assertThat(setup.onto(datapack.resolve("data/brt/structure/other.nbt"))).isEmpty();
    }

    @Test
    void rulesRoundTripThroughProjectSettings() throws IOException {
        Path root = folder.resolve("p");
        new ProjectSettingsStore().save(root, new ProjectSettings("26.3", null));
        List<WorldStructures.Rule> rules = List.of(new WorldStructures.Rule("test", "rooms", "datapack", "brt", "d"));

        new ProjectSettingsStore().saveStructureRules(root, rules);

        assertThat(new ProjectSettingsStore().structureRules(root)).isEqualTo(rules);
        assertThat(new ProjectSettingsStore().load(root).minecraftVersion()).isEqualTo("26.3");
        new ProjectSettingsStore().saveStructureRules(root, List.of());
        assertThat(new ProjectSettingsStore().structureRules(root)).isEmpty();
    }
}
