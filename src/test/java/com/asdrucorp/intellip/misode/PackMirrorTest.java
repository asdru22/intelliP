package com.asdrucorp.intellip.misode;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class PackMirrorTest {

    @TempDir
    Path project;

    @BeforeEach
    void createPacks() throws IOException {
        write("datapack/pack.mcmeta", "{\"pack\": {}}");
        write("datapack/data/minecraft/tags/function/tick.json", "{\"values\": []}");
        write("datapack/data/wands/loot_table/chest.json", "{\"pools\": []}");
        write("datapack/data/wands/function/tick.mcfunction", "say hi");
        write("datapack/data/wands/structure/hut.nbt", "binary");
        write("resourcepack/pack.mcmeta", "{\"pack\": {}}");
        write("resourcepack/assets/wands/textures/item/wand.png", "png");
        write("README.md", "not in a pack");
        write("datapack/notes.txt", "not below data/");
    }

    private void write(String path, String text) throws IOException {
        Path file = project.resolve(path);
        Files.createDirectories(file.getParent());
        Files.writeString(file, text);
    }

    private static List<String> written(PackMirror.Plan plan) {
        return plan.batches().stream().flatMap(batch -> batch.writes().stream()).map(PackMirror.Write::path).toList();
    }

    private static List<String> deleted(PackMirror.Plan plan) {
        return plan.batches().stream().flatMap(batch -> batch.deletes().stream()).toList();
    }

    @Test
    void mirrorsEveryPackFileWithTheProjectsLayout() throws IOException {
        PackMirror.Plan plan = PackMirror.plan(project, Map.of(), "26.3");

        assertThat(plan.stamps()).containsOnlyKeys(
                "datapack/pack.mcmeta",
                "datapack/data/minecraft/tags/function/tick.json",
                "datapack/data/wands/loot_table/chest.json",
                "datapack/data/wands/function/tick.mcfunction",
                "datapack/data/wands/structure/hut.nbt",
                "resourcepack/pack.mcmeta",
                "resourcepack/assets/wands/textures/item/wand.png");
        assertThat(plan.structural()).isTrue();
        assertThat(plan.project().name()).isEqualTo(project.getFileName().toString());
        assertThat(plan.project().namespace()).isEqualTo("wands");
        assertThat(plan.project().version()).isEqualTo("26.3");
        assertThat(plan.project().rootUri()).startsWith("file:///root/projects/intellip-").endsWith("/");
        assertThat(written(plan)).hasSize(7);
    }

    @Test
    void textIsCopiedAndOtherFilesArePlaceholders() throws IOException {
        PackMirror.Plan plan = PackMirror.plan(project, Map.of(), null);
        Map<String, PackMirror.Write> writes = new HashMap<>();
        plan.batches().forEach(batch -> batch.writes().forEach(write -> writes.put(write.path(), write)));

        assertThat(writes.get("datapack/data/wands/loot_table/chest.json").text()).isEqualTo("{\"pools\": []}");
        assertThat(writes.get("datapack/data/wands/function/tick.mcfunction").text()).isEqualTo("say hi");
        assertThat(writes.get("datapack/data/wands/structure/hut.nbt").text()).isEmpty();
        assertThat(writes.get("resourcepack/assets/wands/textures/item/wand.png").stamp())
                .isEqualTo(PackMirror.PLACEHOLDER);
    }

    @Test
    void anUpToDateMirrorSendsNothing() throws IOException {
        PackMirror.Plan first = PackMirror.plan(project, Map.of(), null);
        PackMirror.Plan second = PackMirror.plan(project, first.stamps(), null);

        assertThat(second.isEmpty()).isTrue();
        assertThat(second.structural()).isFalse();
        assertThat(second.stamps()).isEqualTo(first.stamps());
    }

    @Test
    void changedContentIsSentWithoutAReload() throws IOException {
        Map<String, String> mirrored = PackMirror.plan(project, Map.of(), null).stamps();
        Path chest = project.resolve("datapack/data/wands/loot_table/chest.json");
        Files.writeString(chest, "{\"pools\": [{\"rolls\": 1}]}");
        Files.setLastModifiedTime(chest, FileTime.fromMillis(System.currentTimeMillis() + 5_000));

        PackMirror.Plan plan = PackMirror.plan(project, mirrored, null);

        assertThat(written(plan)).containsExactly("datapack/data/wands/loot_table/chest.json");
        assertThat(plan.structural()).isFalse();
    }

    @Test
    void addedAndRemovedFilesNeedAReload() throws IOException {
        Map<String, String> mirrored = PackMirror.plan(project, Map.of(), null).stamps();
        write("datapack/data/wands/predicate/sneaking.json", "{}");

        PackMirror.Plan added = PackMirror.plan(project, mirrored, null);
        assertThat(written(added)).containsExactly("datapack/data/wands/predicate/sneaking.json");
        assertThat(added.structural()).isTrue();

        Files.delete(project.resolve("datapack/data/wands/predicate/sneaking.json"));
        Files.delete(project.resolve("datapack/data/wands/function/tick.mcfunction"));
        PackMirror.Plan removed = PackMirror.plan(project, added.stamps(), null);
        assertThat(written(removed)).isEmpty();
        assertThat(deleted(removed)).containsExactly(
                "datapack/data/wands/function/tick.mcfunction", "datapack/data/wands/predicate/sneaking.json");
        assertThat(removed.structural()).isTrue();
        assertThat(removed.stamps()).doesNotContainKey("datapack/data/wands/function/tick.mcfunction");
    }

    @Test
    void theDiskWinsOverMisodesOwnEdits() throws IOException {
        Map<String, String> mirrored = new HashMap<>(PackMirror.plan(project, Map.of(), null).stamps());
        // Edited in misode: the entry lost its stamp. Created in misode: not on disk.
        mirrored.put("datapack/data/wands/loot_table/chest.json", null);
        mirrored.put("datapack/data/wands/loot_table/from_misode.json", null);

        PackMirror.Plan plan = PackMirror.plan(project, mirrored, null);

        assertThat(written(plan)).containsExactly("datapack/data/wands/loot_table/chest.json");
        assertThat(deleted(plan)).containsExactly("datapack/data/wands/loot_table/from_misode.json");
    }

    @Test
    void largeMirrorsGoInSeveralBatches() throws IOException {
        String big = "x".repeat(PackMirror.BATCH_CHARS / 2 + 1);
        for (int i = 0; i < 4; i++) {
            write("datapack/data/wands/function/big" + i + ".mcfunction", big);
        }

        PackMirror.Plan plan = PackMirror.plan(project, Map.of("datapack/data/gone.json", "1:1"), null);

        assertThat(plan.batches()).hasSizeGreaterThan(1);
        assertThat(plan.batches().getFirst().deletes()).containsExactly("datapack/data/gone.json");
        assertThat(plan.batches().subList(1, plan.batches().size()))
                .allSatisfy(batch -> assertThat(batch.deletes()).isEmpty());
        assertThat(written(plan)).hasSize(11);
    }

    @Test
    void aProjectThatIsItselfAPackMirrorsFromItsRoot() throws IOException {
        Path pack = project.resolve("datapack");
        PackMirror.Plan plan = PackMirror.plan(pack, Map.of(), null);

        assertThat(plan.stamps()).containsKeys("pack.mcmeta", "data/wands/loot_table/chest.json");
    }

    @Test
    void aFolderWithoutPacksHasNoProject() throws IOException {
        Path empty = Files.createDirectories(project.resolve("empty"));
        PackMirror.Plan plan = PackMirror.plan(empty, Map.of(), null);

        assertThat(plan.project()).isNull();
        assertThat(plan.isEmpty()).isTrue();
    }

    @Test
    void theRootIsStablePerFolder() {
        assertThat(PackMirror.rootUri(project)).isEqualTo(PackMirror.rootUri(project.resolve(".")));
        assertThat(PackMirror.rootUri(project)).isNotEqualTo(PackMirror.rootUri(project.resolve("other")));
    }
}
