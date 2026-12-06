package com.asdrucorp.intellip.misode;

import com.asdrucorp.intellip.language.DataPackLayout;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class MisodeGeneratorsTest {

    /** A trimmed copy of misode's src/config.json, in its format. */
    static final String CONFIG = """
            {
              "versions": [{"id": "1.20.4"}, {"id": "1.21.4"}, {"id": "26.2"}, {"id": "26.3"}],
              "generators": [
                {"id": "loot_table", "url": "loot-table"},
                {"id": "recipe", "url": "recipe"},
                {"id": "worldgen/biome", "url": "worldgen/biome", "tags": ["worldgen"]},
                {"id": "worldgen/configured_carver", "url": "worldgen/configured-carver", "maxVersion": "26.2"},
                {"id": "worldgen/carver", "url": "worldgen/carver", "minVersion": "26.3"},
                {"id": "tag/item", "url": "tags/item", "path": "tags/item", "tags": ["tags"]},
                {"id": "tag/function", "url": "tags/function", "path": "tags/function", "tags": ["tags"]},
                {"id": "tag/worldgen/biome", "url": "tags/worldgen/biome", "path": "tags/worldgen/biome", "tags": ["tags"]},
                {"id": "pack_mcmeta", "url": "pack-mcmeta"},
                {"id": "sounds", "url": "assets/sounds", "tags": ["assets"]},
                {"id": "lang", "url": "assets/lang", "path": "lang", "tags": ["assets"]},
                {"id": "text_component", "url": "text-component", "noPath": true},
                {"id": "model", "url": "assets/model", "path": "models", "tags": ["assets"]},
                {"id": "texture_meta", "url": "assets/texture-meta", "path": "textures", "ext": ".png.mcmeta", "tags": ["assets"]},
                {"id": "create:recipes", "url": "create/recipes", "path": "create", "dependency": "create"}
              ]
            }
            """;

    static MisodeGenerators generators() {
        JsonObject config = JsonParser.parseString(CONFIG).getAsJsonObject();
        return MisodeGenerators.fromConfig(config);
    }

    @Test
    void findsTheGeneratorByFolderBelowData() {
        assertThat(generators().find("C:\\packs\\datapack\\data\\my_pack\\loot_table\\blocks\\ore.json", null))
                .map(MisodeGenerators.Generator::url).contains("loot-table");
        assertThat(generators().find("/p/data/ns/worldgen/biome/plains.json", null))
                .map(MisodeGenerators.Generator::id).contains("worldgen/biome");
    }

    @Test
    void tagsUseTheirPath() {
        assertThat(generators().find("/p/data/minecraft/tags/item/logs.json", null))
                .map(MisodeGenerators.Generator::url).contains("tags/item");
    }

    @Test
    void assetGeneratorsLiveBelowAssets() {
        assertThat(generators().find("/p/resourcepack/assets/ns/models/item/sword.json", null))
                .map(MisodeGenerators.Generator::id).contains("model");
        assertThat(generators().find("/p/resourcepack/assets/ns/textures/block/water.png.mcmeta", null))
                .map(MisodeGenerators.Generator::id).contains("texture_meta");
        assertThat(generators().find("/p/data/ns/models/item/sword.json", null)).isEmpty();
    }

    @Test
    void skipsPathlessAndPartnerGenerators() {
        assertThat(generators().find("/p/data/ns/create/mixing/a.json", null)).isEmpty();
        assertThat(generators().find("/p/data/ns/text_component/a.json", null)).isEmpty();
    }

    @Test
    void unrelatedFilesHaveNone() {
        assertThat(generators().find("/p/data/ns/function/tick.mcfunction", null)).isEmpty();
        assertThat(generators().find("/p/data/ns/loot_table/a.txt", null)).isEmpty();
        assertThat(generators().find("/p/README.json", null)).isEmpty();
        assertThat(generators().find(null, null)).isEmpty();
    }

    @Test
    void respectsTheVersionRange() {
        assertThat(generators().find("/p/data/ns/worldgen/configured_carver/a.json", "26.2")).isPresent();
        assertThat(generators().find("/p/data/ns/worldgen/configured_carver/a.json", "26.3")).isEmpty();
        assertThat(generators().find("/p/data/ns/worldgen/carver/a.json", "26.3")).isPresent();
        assertThat(generators().find("/p/data/ns/worldgen/carver/a.json", "26.2")).isEmpty();
        // Versions misode does not know (a new snapshot) filter nothing.
        assertThat(generators().find("/p/data/ns/worldgen/carver/a.json", "27w01a")).isPresent();
    }

    @Test
    void knownVersionOnlyForMisodesVersions() {
        assertThat(generators().knownVersion("26.3")).contains("26.3");
        assertThat(generators().knownVersion("27w01a")).isEmpty();
        assertThat(generators().knownVersion(null)).isEmpty();
    }

    @Test
    void packMcmetaAtAnyPackRoot() {
        assertThat(generators().find("C:\\p\\datapack\\pack.mcmeta", null))
                .map(MisodeGenerators.Generator::url).contains("pack-mcmeta");
        assertThat(generators().find("/p/resourcepack/pack.mcmeta", null))
                .map(MisodeGenerators.Generator::id).contains("pack_mcmeta");
        assertThat(generators().find("/p/data/ns/pack_mcmeta/a.json", null)).isEmpty();
    }

    @Test
    void soundsIsOneFileInTheNamespace() {
        assertThat(generators().find("/p/resourcepack/assets/ns/sounds.json", null))
                .map(MisodeGenerators.Generator::url).contains("assets/sounds");
        assertThat(generators().find("/p/resourcepack/assets/ns/sounds/ambient.json", null)).isEmpty();
        assertThat(generators().find("/p/datapack/data/ns/sounds.json", null)).isEmpty();
        assertThat(generators().find("/p/resourcepack/assets/ns/lang/en_us.json", null))
                .map(MisodeGenerators.Generator::id).contains("lang");
    }

    @Test
    void dataFoldersFollowTheVersionsLayout() {
        DataPackLayout plural = DataPackLayout.legacy(false);
        assertThat(generators().find("/p/data/ns/loot_tables/chest.json", "1.20.4", plural))
                .map(MisodeGenerators.Generator::id).contains("loot_table");
        assertThat(generators().find("/p/data/ns/tags/items/logs.json", "1.20.4", plural))
                .map(MisodeGenerators.Generator::id).contains("tag/item");
        assertThat(generators().find("/p/data/ns/tags/functions/tick.json", "1.20.4", plural))
                .map(MisodeGenerators.Generator::id).contains("tag/function");
        // Folders that were never renamed stay as they are.
        assertThat(generators().find("/p/data/ns/worldgen/biome/plains.json", "1.20.4", plural))
                .map(MisodeGenerators.Generator::id).contains("worldgen/biome");
        assertThat(generators().find("/p/data/ns/tags/worldgen/biome/hot.json", "1.20.4", plural))
                .map(MisodeGenerators.Generator::id).contains("tag/worldgen/biome");
        // The other version's folders are not this version's.
        assertThat(generators().find("/p/data/ns/loot_table/chest.json", "1.20.4", plural)).isEmpty();
        assertThat(generators().find("/p/data/ns/loot_tables/chest.json", "26.3", DataPackLayout.legacy(true))).isEmpty();
    }
}
