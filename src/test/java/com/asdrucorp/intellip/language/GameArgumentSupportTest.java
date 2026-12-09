package com.asdrucorp.intellip.language;

import com.asdrucorp.intellip.language.argument.ArgumentTypeFactory;
import com.asdrucorp.intellip.language.argument.GameArgumentInfo;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** Parsers described by the game's code ({@link GameArgumentInfo}), as the generated grammar of 26.x uses them. */
class GameArgumentSupportTest {

    private static final JsonObject TREE = JsonParser.parseString("""
            {"type": "root", "children": {
              "item": {"type": "literal", "children": {
                "slots": {"type": "argument", "parser": "minecraft:slot_source", "executable": true}}},
              "swing": {"type": "literal", "children": {
                "animation": {"type": "argument", "parser": "minecraft:swing_animation", "executable": true}}},
              "color": {"type": "literal", "children": {
                "value": {"type": "argument", "parser": "minecraft:team_color", "executable": true}}},
              "loot": {"type": "literal", "children": {
                "table": {"type": "argument", "parser": "minecraft:loot_table", "executable": true}}},
              "place": {"type": "literal", "children": {
                "feature": {"type": "argument", "parser": "minecraft:feature", "executable": true}}},
              "future": {"type": "literal", "children": {
                "x": {"type": "argument", "parser": "minecraft:brand_new_parser", "executable": true}}}
            }}""").getAsJsonObject();

    private static final Map<String, GameArgumentInfo> GAME = Map.of(
            "minecraft:slot_source", new GameArgumentInfo("minecraft:slot_source", "minecraft:slot_source",
                    List.of("contents", "armor.*", "armor.head", "weapon.mainhand"), "x/SlotSources.DIRECT_CODEC"),
            "minecraft:swing_animation", new GameArgumentInfo("minecraft:swing_animation", null,
                    List.of("none", "whack", "stab"), null, true),
            "minecraft:team_color", new GameArgumentInfo("minecraft:team_color", null, List.of("black", "dark_blue")),
            "minecraft:feature", new GameArgumentInfo("minecraft:feature", "minecraft:worldgen/feature", List.of(),
                    "x/Feature.DIRECT_CODEC"));

    /** A 26.x layout: the registries these parsers read are data pack kinds. */
    private static final DataPackLayout LAYOUT = DataPackLayout.fromReport(JsonParser.parseString("""
            {"registries": {
              "minecraft:loot_table": {"elements": true, "tags": true},
              "minecraft:slot_source": {"elements": true, "tags": true},
              "minecraft:worldgen/feature": {"elements": true, "tags": true}}}""").getAsJsonObject());

    private final LanguageSupport support = new Languages(
            new CommandTreeLoader(new ArgumentTypeFactory(GameKnowledge.EMPTY.withArguments(GAME))).load(TREE, "test"),
                    GameKnowledge.EMPTY.withResources(new DataResources(LAYOUT, DataPackContents.EMPTY)))
            .withDataPackFiles(List.of("demo/slot_source/hands.json", "demo/loot_table/chest.json",
                    "demo/worldgen/feature/tree.json")).functions();

    private List<String> labels(String text) {
        return support.complete(text, text.length()).items().stream().map(CompletionItem::label).toList();
    }

    @Test
    void parsersWithoutACaseSuggestWhatTheGameSuggests() {
        assertThat(labels("swing ")).containsExactly("none", "stab", "whack");
        assertThat(labels("item ")).contains("armor.*", "contents", "weapon.mainhand", "demo:hands");
    }

    @Test
    void slotRangesAndInlineValuesAreNoErrors() {
        assertThat(support.diagnose("""
                item armor.*
                item demo:hands
                item {type: "minecraft:empty"}
                swing whack"""))
                .isEmpty();
        assertThat(support.highlightLine("item armor.*").getLast().kind()).isEqualTo(TokenKind.IDENTIFIER);
    }

    @Test
    void whatTheGameRejectsIsAnError() {
        assertThat(support.diagnose("swing wiggle")).isNotEmpty();
        assertThat(support.diagnose("item #demo:hands")).isNotEmpty();
        assertThat(support.diagnose("item armor.bogus")).isEmpty();
        assertThat(support.diagnose("place #demo:trees")).isNotEmpty();
        assertThat(support.diagnose("""
                place demo:tree
                place {type: "minecraft:tree"}""")).isEmpty();
    }

    @Test
    void renamedEnumParsersUseTheGamesValues() {
        assertThat(labels("color ")).containsExactly("black", "dark_blue");
        assertThat(support.diagnose("color dark_blue")).isEmpty();
        assertThat(support.diagnose("color pink")).isNotEmpty();
    }

    @Test
    void resourceOrIdParsersTakeIdsAndInlineValues() {
        assertThat(support.diagnose("loot demo:chest\nloot {pools: [{rolls: 1, entries: []}]}")).isEmpty();
        assertThat(labels("loot ")).contains("demo:chest");
        assertThat(labels("place ")).contains("demo:tree");
        assertThat(support.highlightLine("loot {pools: []}").get(1).kind()).isEqualTo(TokenKind.PUNCTUATION);
    }

    @Test
    void registryParsersLinkToProjectFiles() {
        String text = "place demo:tree";
        assertThat(support.linkAt(text, text.indexOf("tree"))).map(DocumentLink::path)
                .contains("demo/worldgen/feature/tree.json");
    }

    @Test
    void parsersNobodyDescribesStillNeverFail() {
        assertThat(support.diagnose("future {a:[1,2]}")).isEmpty();
        assertThat(labels("future ")).isEmpty();
    }
}
