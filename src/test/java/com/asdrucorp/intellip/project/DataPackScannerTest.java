package com.asdrucorp.intellip.project;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

class DataPackScannerTest {

    @TempDir
    Path root;

    private final DataPackScanner scanner = new DataPackScanner();

    private void file(String path) throws IOException {
        Path file = root.resolve(path);
        Files.createDirectories(file.getParent());
        Files.writeString(file, "");
    }

    @Test
    void listsTheDataFolderOfEachPackInTheProject() throws IOException {
        file("datapack/pack.mcmeta");
        file("datapack/data/my_pack/function/tick.mcfunction");
        file("datapack/data/my_pack/advancement/a/b.json");
        file("resourcepack/pack.mcmeta");
        file("resourcepack/assets/my_pack/models/item/x.json");
        file("notes/data/other/function/not_a_pack.mcfunction");

        DataPackScanner.Result result = scanner.scan(root);

        assertThat(result.files()).containsExactlyInAnyOrder(
                "my_pack/function/tick.mcfunction", "my_pack/advancement/a/b.json");
        Path data = root.resolve("datapack/data");
        assertThat(result.directories()).contains(root, root.resolve("datapack"), data,
                data.resolve("my_pack"), data.resolve("my_pack/advancement/a"));
        assertThat(result.packs()).containsExactly(root.resolve("datapack"));
    }

    @Test
    void resourcePacksAreListedForAssetLinks() throws IOException {
        file("datapack/pack.mcmeta");
        file("datapack/data/my_pack/function/tick.mcfunction");
        file("resourcepack/pack.mcmeta");
        file("resourcepack/assets/my_pack/items/wand.json");
        file("resourcepack/assets/my_pack/textures/item/wand.png");

        DataPackScanner.Result result = scanner.scan(root);

        assertThat(result.assetFiles()).containsExactlyInAnyOrder(
                "my_pack/items/wand.json", "my_pack/textures/item/wand.png");
        assertThat(result.resourcePacks()).containsExactly(root.resolve("resourcepack"));
        assertThat(result.files()).containsExactly("my_pack/function/tick.mcfunction");
        assertThat(result.directories()).contains(root.resolve("resourcepack/assets/my_pack/items"));
    }

    @Test
    void theProjectFolderCanBeThePack() throws IOException {
        file("pack.mcmeta");
        file("data/minecraft/tags/function/load.json");

        assertThat(scanner.scan(root).files()).containsExactly("minecraft/tags/function/load.json");
    }

    @Test
    void aFolderWithoutPacksHasNoFiles() throws IOException {
        file("readme.md");

        DataPackScanner.Result result = scanner.scan(root);

        assertThat(result.files()).isEmpty();
        assertThat(result.directories()).containsExactly(root);
    }
}
