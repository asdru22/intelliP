package com.asdrucorp.intellip.language;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class DataPackContentsTest {

    private final DataPackContents contents = DataPackContents.of(List.of(
            "minecraft/advancement/story/root.json",
            "minecraft/advancement/story/mine_stone.json",
            "my_pack/advancement/first.json",
            "my_pack/advancements_old/ignored.json",
            "my_pack/function/tick.mcfunction",
            "my_pack/function/notes.txt",
            "my_pack/function/Bad Name.mcfunction",
            "my_pack\\function\\util\\math.mcfunction",
            "minecraft/worldgen/biome/plains.json",
            "pack.png"));

    @Test
    void assetFoldersHoldIdsOfAnyExtension() {
        DataPackContents assets = DataPackContents.of(java.util.List.of("demo/textures/item/wand.png",
                "demo/textures/item/wand.png.mcmeta", "demo/models/item/wand.json", "minecraft/models/block/stone.json"));

        org.assertj.core.api.Assertions.assertThat(assets.folders()).containsExactly("models", "textures");
        org.assertj.core.api.Assertions.assertThat(assets.ids("textures")).containsExactly("demo:item/wand");
        org.assertj.core.api.Assertions.assertThat(assets.file("textures", "demo:item/wand"))
                .contains("demo/textures/item/wand.png");
        org.assertj.core.api.Assertions.assertThat(assets.file("models", "block/stone"))
                .contains("minecraft/models/block/stone.json");
        org.assertj.core.api.Assertions.assertThat(assets.file("models", "demo:item/missing")).isEmpty();
    }

    @Test
    void idsOfAFolderAcrossNamespaces() {
        assertThat(contents.ids("advancement", ".json"))
                .containsExactly("minecraft:story/mine_stone", "minecraft:story/root", "my_pack:first");
    }

    @Test
    void onlyFilesWithTheExtensionAndAValidName() {
        assertThat(contents.ids("function", ".mcfunction")).containsExactly("my_pack:tick", "my_pack:util/math");
    }

    @Test
    void nestedFoldersAreOneRange() {
        assertThat(contents.ids("worldgen/biome", ".json")).containsExactly("minecraft:plains");
        assertThat(contents.ids("worldgen", ".json")).containsExactly("minecraft:biome/plains");
        assertThat(contents.ids("advancements", ".json")).isEmpty();
    }

    @Test
    void plusMergesAndDeduplicates() {
        DataPackContents project = DataPackContents.of(List.of(
                "minecraft/advancement/story/root.json", "other/advancement/x.json"));

        assertThat(contents.plus(project).ids("advancement", ".json")).containsExactly(
                "minecraft:story/mine_stone", "minecraft:story/root", "my_pack:first", "other:x");
        assertThat(contents.plus(DataPackContents.EMPTY)).isSameAs(contents);
    }
}
