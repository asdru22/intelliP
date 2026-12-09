package com.asdrucorp.intellip.language.json;

import com.asdrucorp.intellip.language.GameKnowledge;

import com.asdrucorp.intellip.language.DataPackContents;
import com.asdrucorp.intellip.language.DataResources;
import com.asdrucorp.intellip.language.FallbackGrammar;
import com.asdrucorp.intellip.language.LanguageSupport;
import com.asdrucorp.intellip.language.Languages;
import com.asdrucorp.intellip.language.RegistryData;
import com.google.gson.JsonParser;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;

/**
 * A tiny stand-in for a version's vanilla data pack and registries, shaped like the real 26.3 files, so JSON support
 * is tested without the server jar (no network in tests, ever).
 */
final class VanillaSample {

    static final RegistryData REGISTRIES = new RegistryData(Map.of(
            "minecraft:item", List.of("minecraft:stone", "minecraft:diamond", "minecraft:diamond_sword",
                    "minecraft:oak_planks", "minecraft:oak_log", "minecraft:stick"),
            "minecraft:block", List.of("minecraft:stone", "minecraft:dirt", "minecraft:oak_log"),
            "minecraft:loot_pool_entry_type", List.of("minecraft:item", "minecraft:tag", "minecraft:empty",
                    "minecraft:alternatives"),
            "minecraft:loot_function_type", List.of("minecraft:set_count", "minecraft:enchant_randomly"),
            "minecraft:recipe_serializer", List.of("minecraft:crafting_shaped", "minecraft:crafting_shapeless",
                    "minecraft:smelting"),
            "minecraft:trigger_type", List.of("minecraft:inventory_changed", "minecraft:tick")));

    /** Vanilla JSON files by path below {@code data/}. */
    static final Map<String, String> FILES = Map.of(
            "minecraft/loot_table/blocks/stone.json", """
                    {"type": "minecraft:block", "pools": [{"rolls": 1,
                      "entries": [{"type": "minecraft:item", "name": "minecraft:stone"}]}]}""",
            "minecraft/loot_table/chests/dungeon.json", """
                    {"type": "minecraft:chest", "pools": [{"rolls": {"type": "minecraft:uniform", "min": 1, "max": 3},
                      "entries": [
                        {"type": "minecraft:item", "name": "minecraft:diamond", "weight": 5,
                         "functions": [{"function": "minecraft:set_count", "count": 2},
                                       {"function": "minecraft:set_components",
                                        "components": {"minecraft:trim": {"pattern": "minecraft:coast"}}}]},
                        {"type": "minecraft:empty", "weight": 1}]}]}""",
            "minecraft/recipe/oak_planks.json", """
                    {"type": "minecraft:crafting_shapeless", "category": "building", "ingredients": ["#minecraft:logs"],
                     "result": {"id": "minecraft:oak_planks", "count": 4}}""",
            "minecraft/recipe/diamond_sword.json", """
                    {"type": "minecraft:crafting_shaped", "category": "equipment", "pattern": ["X", "X", "#"],
                     "key": {"X": "minecraft:diamond", "#": "minecraft:stick"}, "show_notification": false,
                     "result": {"id": "minecraft:diamond_sword"}}""",
            "minecraft/advancement/story/root.json", """
                    {"criteria": {"get": {"trigger": "minecraft:inventory_changed",
                       "conditions": {"items": [{"items": "minecraft:diamond"}]}}},
                     "display": {"icon": {"id": "minecraft:diamond"}, "frame": "task", "title": {"translate": "a"}},
                     "requirements": [["get"]]}""",
            "minecraft/advancement/story/mine.json", """
                    {"parent": "minecraft:story/root", "criteria": {"t": {"trigger": "minecraft:tick"}},
                     "display": {"frame": "goal"}}""");

    /** Every vanilla file name, including tags the builder does not learn from. */
    static final DataPackContents CONTENTS = DataPackContents.of(concat(FILES.keySet(),
            List.of("minecraft/tags/item/logs.json", "minecraft/tags/block/logs.json",
                    "minecraft/tags/function/tick.json")));

    static final DataResources RESOURCES = new DataResources(FallbackGrammar.layout(), CONTENTS);

    private VanillaSample() {
    }

    /** Default components of two items, shaped like the data generator's item components report. */
    static final List<String> ITEM_COMPONENTS = List.of(
            "{\"minecraft:item_model\": \"minecraft:diamond\", \"minecraft:max_stack_size\": 64}",
            "{\"minecraft:item_model\": \"minecraft:diamond_sword\", \"minecraft:max_stack_size\": 1,"
                    + " \"minecraft:max_damage\": 1561}");

    static JsonSchema schema() {
        JsonSchemaBuilder builder = new JsonSchemaBuilder(FallbackGrammar.layout());
        FILES.forEach((path, json) -> builder.add(path, JsonParser.parseString(json)));
        ITEM_COMPONENTS.forEach(components -> builder.addItemComponents(JsonParser.parseString(components)));
        return builder.build(REGISTRIES, RESOURCES);
    }

    /** The version's root language support, as {@code VersionLoader} builds it. */
    static Languages languages() {
        return new Languages(FallbackGrammar.grammar(), GameKnowledge.EMPTY.withRegistries(REGISTRIES)
                .withSchema(schema()).withResources(RESOURCES));
    }

    /** JSON support for {@code path} in a project with {@code projectFiles} (relative to {@code data/}). */
    static JsonLanguageSupport json(String path, String... projectFiles) {
        LanguageSupport support = languages().withDataPackFiles(List.of(projectFiles)).forFile(path);
        return (JsonLanguageSupport) support;
    }

    /** JSON support for {@code path} in a project whose resource packs hold {@code assetFiles} (relative to {@code assets/}). */
    static JsonLanguageSupport jsonWithAssets(String path, String... assetFiles) {
        LanguageSupport support = languages().withResourcePackFiles(List.of(assetFiles)).forFile(path);
        return (JsonLanguageSupport) support;
    }

    private static List<String> concat(Collection<String> a, Collection<String> b) {
        List<String> all = new ArrayList<>(a);
        all.addAll(b);
        return all;
    }
}
