package com.asdrucorp.intellip.minecraft;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class VanillaFilesTest {

    @TempDir
    Path versionDir;

    private static byte[] zip(Map<String, byte[]> entries) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(bytes)) {
            for (Map.Entry<String, byte[]> entry : entries.entrySet()) {
                zip.putNextEntry(new ZipEntry(entry.getKey()));
                zip.write(entry.getValue());
                zip.closeEntry();
            }
        }
        return bytes.toByteArray();
    }

    private static byte[] text(String text) {
        return text.getBytes(StandardCharsets.UTF_8);
    }

    /** A bundler server jar (game jar nested) and a client jar. */
    private VanillaFiles version() throws IOException {
        Map<String, byte[]> game = new LinkedHashMap<>();
        game.put("data/minecraft/recipe/stick.json", text("{\"type\":\"minecraft:crafting_shaped\"}"));
        game.put("data/minecraft/recipe/stone_stairs.json", text("{}"));
        game.put("data/minecraft/tags/block/logs.json", text("{\"values\":[]}"));
        game.put("data/minecraft/datapacks/bundle/data/minecraft/recipe/bundle.json", text("{}"));
        Map<String, byte[]> server = new LinkedHashMap<>();
        server.put("META-INF/versions/26.3/server-26.3.jar", zip(game));
        Files.write(versionDir.resolve("server.jar"), zip(server));
        Map<String, byte[]> client = new LinkedHashMap<>();
        client.put("assets/minecraft/models/block/stone.json", text("{\"parent\":\"block/cube_all\"}"));
        client.put("assets/minecraft/textures/block/stone.png", new byte[]{(byte) 0x89, 'P', 'N', 'G'});
        client.put("assets/.mcassetsroot", new byte[0]);
        Files.write(versionDir.resolve("client.jar"), zip(client));
        return VanillaFiles.of(versionDir, "26.3");
    }

    @Test
    void listsDataAndAssetsAsOneTreeOfFolders() throws IOException {
        VanillaFiles files = version();

        assertThat(files.version()).isEqualTo("26.3");
        assertThat(files.size()).isEqualTo(5);
        assertThat(files.children("")).containsExactly(
                new VanillaFiles.Entry("assets", "assets", true), new VanillaFiles.Entry("data", "data", true));
        assertThat(files.children("data/minecraft")).extracting(VanillaFiles.Entry::name)
                .containsExactly("recipe", "tags");
        assertThat(files.children("data/minecraft/recipe")).containsExactly(
                new VanillaFiles.Entry("stick.json", "data/minecraft/recipe/stick.json", false),
                new VanillaFiles.Entry("stone_stairs.json", "data/minecraft/recipe/stone_stairs.json", false));
        // feature packs are no part of the default data
        assertThat(files.children("data/minecraft/datapacks")).isEmpty();
        assertThat(files.children("nowhere")).isEmpty();
    }

    @Test
    void foldersComeBeforeFiles() {
        VanillaFiles files = VanillaFiles.of(versionDir, "x", List.of("data/a/z.json", "data/a/b/c.json"));
        assertThat(files.children("data/a")).extracting(VanillaFiles.Entry::name).containsExactly("b", "z.json");
    }

    @Test
    void searchRanksNamesBeforePaths() throws IOException {
        VanillaFiles files = version();

        assertThat(files.search("stone", 10)).extracting(VanillaFiles.Entry::path).containsExactly(
                "assets/minecraft/models/block/stone.json", "assets/minecraft/textures/block/stone.png",
                "data/minecraft/recipe/stone_stairs.json");
        assertThat(files.search("recipe st", 10)).extracting(VanillaFiles.Entry::name)
                .containsExactly("stick.json", "stone_stairs.json");
        assertThat(files.search("block LOGS", 10)).extracting(VanillaFiles.Entry::name).containsExactly("logs.json");
        assertThat(files.search("stone", 1)).hasSize(1);
        assertThat(files.search("  ", 10)).isEmpty();
    }

    @Test
    void extractsAFileOutOfItsJarOnce() throws IOException {
        VanillaFiles files = version();

        Path recipe = files.extract("data/minecraft/recipe/stick.json");
        assertThat(recipe).isEqualTo(versionDir.resolve("vanilla/data/minecraft/recipe/stick.json"));
        assertThat(Files.readString(recipe)).isEqualTo("{\"type\":\"minecraft:crafting_shaped\"}");
        Path model = files.extract("assets/minecraft/models/block/stone.json");
        assertThat(Files.readString(model)).contains("cube_all");

        // read again from disk, not the jar
        Files.delete(versionDir.resolve("server.jar"));
        assertThat(files.extract("data/minecraft/recipe/stick.json")).isEqualTo(recipe);
    }

    @Test
    void extractsFromTheGameJarTheGeneratorExtracted() throws IOException {
        Map<String, byte[]> game = new LinkedHashMap<>();
        game.put("data/minecraft/loot_table/a.json", text("{\"pools\":[]}"));
        Path versions = Files.createDirectories(versionDir.resolve("work/versions/26.3"));
        Files.write(versions.resolve("server-26.3.jar"), zip(game));
        VanillaFiles files = VanillaFiles.of(versionDir, "26.3");

        assertThat(Files.readString(files.extract("data/minecraft/loot_table/a.json"))).isEqualTo("{\"pools\":[]}");
    }

    @Test
    void listsAndExtractsTheItemComponentReports() throws IOException {
        Path reports = Files.createDirectories(VersionLoader.itemComponentReports(versionDir));
        Files.writeString(reports.resolve("stick.json"), "{\"components\":{\"minecraft:max_stack_size\":64}}");
        Files.writeString(reports.resolve("diamond.json"), "{\"components\":{}}");
        VanillaFiles files = version();

        assertThat(files.children("")).extracting(VanillaFiles.Entry::name)
                .containsExactly("assets", "data", "item_components");
        assertThat(files.children("item_components")).extracting(VanillaFiles.Entry::path)
                .containsExactly("item_components/diamond.json", "item_components/stick.json");
        Path stick = files.extract("item_components/stick.json");
        assertThat(stick).isEqualTo(versionDir.resolve("vanilla/item_components/stick.json"));
        assertThat(Files.readString(stick)).contains("max_stack_size");
        assertThatThrownBy(() -> files.extract("item_components/missing.json")).isInstanceOf(IOException.class);
    }

    @Test
    void refusesPathsThatAreNoVanillaFile() throws IOException {
        VanillaFiles files = version();

        assertThatThrownBy(() -> files.extract("data/minecraft/recipe/missing.json")).isInstanceOf(IOException.class);
        assertThatThrownBy(() -> files.extract("data/minecraft/recipe")).isInstanceOf(IOException.class);
        assertThatThrownBy(() -> VanillaFiles.NONE.extract("data/x.json")).isInstanceOf(IOException.class);
        assertThat(VanillaFiles.NONE.isEmpty()).isTrue();
    }
}
