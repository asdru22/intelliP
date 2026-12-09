package com.asdrucorp.intellip.language;

import com.asdrucorp.intellip.language.argument.ArgumentTypeFactory;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** Completion of data-driven resources: vanilla data plus the project's packs, in the active version's layout. */
class DataPackCompletionTest {

    /** Stands in for the vanilla data pack inside the server jar. */
    private static final DataPackContents VANILLA = DataPackContents.of(List.of(
            "minecraft/advancement/story/root.json",
            "minecraft/loot_table/chests/simple_dungeon.json",
            "minecraft/recipe/stone_bricks.json",
            "minecraft/tags/block/logs.json",
            "minecraft/tags/item/logs.json"));

    private static final List<String> PROJECT = List.of(
            "my_pack/function/tick.mcfunction",
            "my_pack/function/util/math.mcfunction",
            "minecraft/tags/function/tick.json",
            "my_pack/advancement/first_steps.json",
            "my_pack/loot_table/treasure.json",
            "my_pack/predicate/is_night.json",
            "my_pack/recipe/magic_wand.json",
            "my_pack/tags/block/soft.json");

    private final Languages languages = new Languages(FallbackGrammar.grammar(), GameKnowledge.EMPTY
            .withResources(new DataResources(FallbackGrammar.layout(), VANILLA))).withDataPackFiles(PROJECT);
    private final LanguageSupport support = languages.functions();

    private List<String> inserts(String text) {
        return support.complete(text, text.length()).items().stream().map(CompletionItem::insertText).toList();
    }

    @Test
    void functionsAndFunctionTagsFromTheProject() {
        assertThat(inserts("function ")).contains("my_pack:tick", "my_pack:util/math", "#minecraft:tick");
        assertThat(inserts("function my_pack:u")).containsExactly("my_pack:util/math");
        assertThat(inserts("function #")).containsExactly("#minecraft:tick");
    }

    @Test
    void advancementsFromVanillaAndTheProject() {
        assertThat(inserts("advancement grant @s only "))
                .containsExactly("minecraft:story/root", "my_pack:first_steps");
    }

    @Test
    void lootTablesPredicatesAndRecipes() {
        assertThat(inserts("loot give @s loot ")).containsExactly("minecraft:chests/simple_dungeon", "my_pack:treasure");
        assertThat(inserts("execute if predicate ")).containsExactly("my_pack:is_night");
        assertThat(inserts("recipe give @s magic")).containsExactly("my_pack:magic_wand");
    }

    @Test
    void matchesWithoutNamespace() {
        assertThat(inserts("loot give @s loot simple")).containsExactly("minecraft:chests/simple_dungeon");
    }

    @Test
    void blockPredicateSuggestsBlockTags() {
        assertThat(inserts("execute if block ~ ~ ~ #")).containsExactly("#minecraft:logs", "#my_pack:soft");
        assertThat(inserts("execute if block ~ ~ ~ #so")).containsExactly("#my_pack:soft");
    }

    @Test
    void projectFilesReplaceThePreviousOnes() {
        LanguageSupport updated = languages.withDataPackFiles(List.of("my_pack/function/load.mcfunction")).functions();
        String text = "function my_pack:";

        assertThat(updated.complete(text, text.length()).items()).extracting(CompletionItem::insertText)
                .containsExactly("my_pack:load");
    }

    @Test
    void foldersOfAnotherVersionAreNotSuggested() {
        // A 1.20 folder name in a project for a current version: the game ignores it, so does completion.
        LanguageSupport stale = languages.withDataPackFiles(List.of("my_pack/functions/old.mcfunction")).functions();
        String text = "function my_pack:";

        assertThat(stale.complete(text, text.length()).items()).isEmpty();
    }

    @Test
    void legacyVersionsUsePluralFoldersAndNamedResourceLocations() {
        // Before 1.20.5 advancement ids were plain resource_location arguments, and folders were plural.
        CommandGrammar legacy = new CommandTreeLoader(new ArgumentTypeFactory(GameKnowledge.EMPTY)).load(
                JsonParser.parseString("""
                        {"type":"root","children":{
                          "advancement":{"type":"literal","children":{"grant":{"type":"literal","children":{
                            "targets":{"type":"argument","parser":"minecraft:entity",
                              "properties":{"type":"players","amount":"multiple"},"children":{
                              "only":{"type":"literal","children":{"advancement":{"type":"argument",
                                "parser":"minecraft:resource_location","executable":true}}}}}}}}},
                          "function":{"type":"literal","children":{"name":{"type":"argument",
                            "parser":"minecraft:function","executable":true}}}}}
                        """).getAsJsonObject(), "1.20.4");
        LanguageSupport old = new Languages(legacy, GameKnowledge.EMPTY
                .withResources(new DataResources(DataPackLayout.legacy(false), DataPackContents.EMPTY)))
                .withDataPackFiles(List.of("my_pack/advancements/root.json", "my_pack/functions/tick.mcfunction",
                        "my_pack/function/new_style.mcfunction", "minecraft/tags/functions/load.json"))
                .functions();

        String grant = "advancement grant @s only ";
        assertThat(old.complete(grant, grant.length()).items()).extracting(CompletionItem::insertText)
                .containsExactly("my_pack:root");
        String function = "function ";
        assertThat(old.complete(function, function.length()).items()).extracting(CompletionItem::insertText)
                .containsExactly("#minecraft:load", "my_pack:tick");
    }

    @Test
    void highlightingAndDiagnosticsDoNotDependOnResources() {
        assertThat(support.diagnose("function my_pack:does_not_exist")).isEmpty();
        assertThat(support.highlightLine("function my_pack:tick"))
                .isEqualTo(FallbackGrammar.languageSupport().highlightLine("function my_pack:tick"));
    }
}
