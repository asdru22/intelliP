package com.asdrucorp.intellip.language;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class DataPackLayoutTest {

    /** A slice of a real {@code reports/datapack.json} (26.3), plus a registry from a future version. */
    private static final JsonObject REPORT = JsonParser.parseString("""
            {
              "others": {
                "function": {"elements": true, "format": "mcfunction", "stable": true, "tags": true},
                "structure": {"elements": true, "format": "structure", "stable": true, "tags": false}
              },
              "registries": {
                "minecraft:advancement": {"elements": true, "stable": true, "tags": true},
                "minecraft:block": {"elements": false, "stable": true, "tags": true},
                "minecraft:worldgen/biome": {"elements": true, "stable": true, "tags": true},
                "minecraft:brand_new_thing": {"elements": true, "stable": false, "tags": false}
              }
            }
            """).getAsJsonObject();

    @Test
    void topFoldersAreWhatTheGameReadsBelowANamespace() {
        assertThat(DataPackLayout.fromReport(REPORT).topFolders()).containsExactly(
                "advancement", "brand_new_thing", "function", "structure", "tags", "worldgen");
    }

    @Test
    void reportGivesFoldersExtensionsAndTagFolders() {
        DataPackLayout layout = DataPackLayout.fromReport(REPORT);

        assertThat(layout.kind("function"))
                .isEqualTo(new DataPackLayout.Kind("function", "function", ".mcfunction", "tags/function"));
        assertThat(layout.kind("structure"))
                .isEqualTo(new DataPackLayout.Kind("structure", "structure", ".nbt", null));
        assertThat(layout.kind("minecraft:advancement").folder()).isEqualTo("advancement");
        assertThat(layout.kind("advancement").folder()).isEqualTo("advancement");
        assertThat(layout.kind("minecraft:worldgen/biome").tagFolder()).isEqualTo("tags/worldgen/biome");
    }

    @Test
    void reportSaysWhichKindsHaveElementsAndTags() {
        DataPackLayout layout = DataPackLayout.fromReport(REPORT);

        assertThat(layout.kind("minecraft:block").folder()).isNull();
        assertThat(layout.kind("minecraft:block").tagFolder()).isEqualTo("tags/block");
        assertThat(layout.kind("minecraft:brand_new_thing").folder()).isEqualTo("brand_new_thing");
        assertThat(layout.kind("minecraft:brand_new_thing").tagFolder()).isNull();
    }

    @Test
    void unknownKindsFollowTheRegistryConvention() {
        DataPackLayout layout = DataPackLayout.fromReport(REPORT);

        assertThat(layout.kind("minecraft:not_in_report"))
                .isEqualTo(new DataPackLayout.Kind("minecraft:not_in_report", "not_in_report", ".json", "tags/not_in_report"));
        assertThat(layout.kind("modded:gizmo").folder()).isEqualTo("modded/gizmo");
    }

    @Test
    void legacyLayoutUsesPluralFoldersBeforeFormat45() {
        DataPackLayout plural = DataPackLayout.legacy(false);

        assertThat(plural.kind("function").folder()).isEqualTo("functions");
        assertThat(plural.kind("function").tagFolder()).isEqualTo("tags/functions");
        assertThat(plural.kind("minecraft:loot_table").folder()).isEqualTo("loot_tables");
        assertThat(plural.kind("minecraft:item_modifier").folder()).isEqualTo("item_modifiers");
        assertThat(plural.kind("structure").folder()).isEqualTo("structures");
        assertThat(plural.kind("minecraft:block").tagFolder()).isEqualTo("tags/blocks");
        // Folders that were never plural stay singular.
        assertThat(plural.kind("minecraft:damage_type").folder()).isEqualTo("damage_type");
        assertThat(plural.kind("minecraft:worldgen/biome").tagFolder()).isEqualTo("tags/worldgen/biome");
    }

    @Test
    void legacyLayoutFromFormat45IsSingular() {
        DataPackLayout singular = DataPackLayout.legacy(true);

        assertThat(singular.kind("function").folder()).isEqualTo("function");
        assertThat(singular.kind("minecraft:recipe").folder()).isEqualTo("recipe");
        assertThat(singular.kind("minecraft:item").tagFolder()).isEqualTo("tags/item");
    }

    @Test
    void locateTellsTheKindTagAndIdOfAFile() {
        DataPackLayout layout = DataPackLayout.fromReport(REPORT);

        assertThat(layout.locate("demo/advancement/story/first.json")).hasValueSatisfying(file -> {
            assertThat(file.kind().id()).isEqualTo("minecraft:advancement");
            assertThat(file.tag()).isFalse();
            assertThat(file.id()).isEqualTo("demo:story/first");
        });
        assertThat(layout.locate("demo/worldgen/biome/hills.json")).map(f -> f.kind().id())
                .contains("minecraft:worldgen/biome");
        assertThat(layout.locate("demo/tags/worldgen/biome/hot.json")).hasValueSatisfying(file -> {
            assertThat(file.kind().id()).isEqualTo("minecraft:worldgen/biome");
            assertThat(file.tag()).isTrue();
            assertThat(file.id()).isEqualTo("demo:hot");
        });
        assertThat(layout.locate("demo/tags/block/ores/gold.json")).map(f -> f.kind().id() + " " + f.id())
                .contains("minecraft:block demo:ores/gold");
        assertThat(layout.locate("demo/function/tick.mcfunction")).map(f -> f.kind().id()).contains("function");
    }

    @Test
    void unknownFoldersFollowTheRegistryConvention() {
        DataPackLayout layout = DataPackLayout.fromReport(REPORT);

        assertThat(layout.locate("demo/painting_variant/sun.json")).map(f -> f.kind().id())
                .contains("minecraft:painting_variant");
        assertThat(layout.locate("demo/worldgen/noise/hills.json")).map(f -> f.kind().id())
                .contains("minecraft:worldgen/noise");
        assertThat(layout.locate("demo/loose.json")).isEmpty();
        assertThat(layout.locate("loose.json")).isEmpty();
    }

    @Test
    void dataPathFindsThePartBelowTheDataFolder() {
        DataPackLayout layout = DataPackLayout.fromReport(REPORT);

        assertThat(layout.dataPath("C:\\packs\\demo\\datapack\\data\\demo\\advancement\\a.json"))
                .contains("demo/advancement/a.json");
        // A "data" folder inside the pack does not win over the pack's own data folder.
        assertThat(layout.dataPath("/x/data/demo/advancement/data/b.json")).contains("demo/advancement/data/b.json");
        assertThat(layout.dataPath("/x/data/demo/function/data/sub/c.mcfunction"))
                .contains("demo/function/data/sub/c.mcfunction");
        assertThat(layout.dataPath("/x/datapack/pack.mcmeta")).isEmpty();
    }

    @Test
    void pathOfAReference() {
        DataPackLayout layout = DataPackLayout.fromReport(REPORT);

        assertThat(layout.path("demo:tick", "function")).contains("demo/function/tick.mcfunction");
        assertThat(layout.path("#logs", "minecraft:block")).contains("minecraft/tags/block/logs.json");
        assertThat(layout.path("minecraft:stone", "minecraft:block")).isEmpty();
    }
}
