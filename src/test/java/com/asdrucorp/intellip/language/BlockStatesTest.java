package com.asdrucorp.intellip.language;

import com.asdrucorp.intellip.language.argument.ArgumentTypeFactory;
import com.asdrucorp.intellip.language.json.JsonResources;
import com.asdrucorp.intellip.language.json.JsonSchema;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** Block states in commands and JSON, against a small {@code blocks.json}. */
class BlockStatesTest {

    private static final BlockStates BLOCKS = BlockStates.fromReport(JsonParser.parseString("""
            {
              "minecraft:stone": {"states": [{"id": 1, "default": true}]},
              "minecraft:oak_stairs": {
                "properties": {"facing": ["north", "south", "west", "east"], "half": ["top", "bottom"],
                               "waterlogged": ["true", "false"]},
                "states": [{"id": 2, "default": true, "properties": {"facing": "north"}}]},
              "minecraft:oak_log": {"properties": {"axis": ["x", "y", "z"]}, "states": []}
            }""").getAsJsonObject());

    private final Languages languages = commands();
    private final LanguageSupport support = languages.functions();

    private static Languages commands() {
        RegistryData registries = RegistryData.fromReport(FallbackGrammar.read("/minecraft/fallback/registries.json"));
        RegistryData withStairs = new RegistryData(Map.of("minecraft:block",
                List.of("minecraft:stone", "minecraft:oak_stairs", "minecraft:oak_log"),
                "minecraft:item", registries.entries("minecraft:item")));
        CommandGrammar grammar = new CommandTreeLoader(new ArgumentTypeFactory(GameKnowledge.EMPTY
                .withRegistries(withStairs).withBlocks(BLOCKS)))
                .load(FallbackGrammar.read("/minecraft/fallback/commands.json"), "test");
        return new Languages(grammar, GameKnowledge.EMPTY.withRegistries(withStairs).withBlocks(BLOCKS)
                .withResources(new DataResources(FallbackGrammar.layout(), DataPackContents.EMPTY)));
    }

    private List<String> inserts(String text) {
        return support.complete(text, text.length()).items().stream().map(CompletionItem::insertText).toList();
    }

    private List<Diagnostic> diagnose(String text) {
        return support.diagnose(text);
    }

    @Test
    void validStatesGiveNoProblem() {
        assertThat(diagnose("setblock ~ ~ ~ minecraft:oak_stairs[facing=north,half=top]")).isEmpty();
        assertThat(diagnose("setblock ~ ~ ~ oak_stairs[facing=north, half=top]")).isEmpty();
        assertThat(diagnose("setblock ~ ~ ~ oak_stairs[]")).isEmpty();
        assertThat(diagnose("setblock ~ ~ ~ stone")).isEmpty();
    }

    @Test
    void unknownPropertyIsReportedWithADidYouMean() {
        String line = "setblock ~ ~ ~ oak_stairs[facin=north]";
        List<Diagnostic> problems = diagnose(line);
        assertThat(problems).hasSize(1);
        assertThat(problems.getFirst().message()).contains("no property 'facin'").contains("did you mean 'facing'");
        assertThat(line.substring(problems.getFirst().start(), problems.getFirst().end())).isEqualTo("facin");
    }

    @Test
    void unknownValueCoversOnlyTheValue() {
        String line = "setblock ~ ~ ~ oak_stairs[facing=nort,half=top]";
        List<Diagnostic> problems = diagnose(line);
        assertThat(problems).hasSize(1);
        assertThat(problems.getFirst().message()).contains("does not take 'nort'").contains("did you mean 'north'");
        assertThat(line.substring(problems.getFirst().start(), problems.getFirst().end())).isEqualTo("nort");
    }

    @Test
    void duplicateAndIncompleteProperties() {
        assertThat(diagnose("setblock ~ ~ ~ oak_stairs[half=top,half=bottom]")).singleElement()
                .satisfies(d -> assertThat(d.message()).contains("only be set once"));
        assertThat(diagnose("setblock ~ ~ ~ oak_stairs[half]")).singleElement()
                .satisfies(d -> assertThat(d.message()).contains("Expected '='"));
        assertThat(diagnose("setblock ~ ~ ~ oak_stairs[half=]")).singleElement()
                .satisfies(d -> assertThat(d.message()).contains("Expected a value"));
    }

    @Test
    void blockWithoutPropertiesTakesNone() {
        assertThat(diagnose("setblock ~ ~ ~ stone[axis=y]")).singleElement()
                .satisfies(d -> assertThat(d.message()).contains("Block minecraft:stone has no property 'axis'"));
    }

    @Test
    void tagsAcceptAnyPropertySomeBlockHas() {
        assertThat(diagnose("execute if block ~ ~ ~ #minecraft:logs[axis=y]")).isEmpty();
        assertThat(diagnose("execute if block ~ ~ ~ #minecraft:logs[nothing=y]")).hasSize(1);
        assertThat(inserts("execute if block ~ ~ ~ #minecraft:logs[")).contains("axis=", "facing=", "half=");
    }

    @Test
    void unknownBlocksAreNotChecked() {
        assertThat(diagnose("setblock ~ ~ ~ modded:thing[anything=goes]")).isEmpty();
    }

    @Test
    void itemComponentsAreNotBlockStates() {
        assertThat(diagnose("give @s minecraft:stone[custom_name='x']")).isEmpty();
    }

    @Test
    void completesPropertyNamesThenValues() {
        assertThat(inserts("setblock ~ ~ ~ oak_stairs[")).containsExactly("facing=", "half=", "waterlogged=");
        assertThat(inserts("setblock ~ ~ ~ oak_stairs[fa")).containsExactly("facing=");
        assertThat(inserts("setblock ~ ~ ~ oak_stairs[facing=")).containsExactly("east", "north", "south", "west");
        assertThat(inserts("setblock ~ ~ ~ oak_stairs[facing=so")).containsExactly("south");
        assertThat(inserts("setblock ~ ~ ~ oak_stairs[facing=north,")).containsExactly("half=", "waterlogged=");
    }

    @Test
    void completionReplacesOnlyTheWordUnderTheCaret() {
        String text = "setblock ~ ~ ~ oak_stairs[facing=north,ha";
        CompletionResult result = support.complete(text, text.length());
        assertThat(text.substring(result.replaceStart())).isEqualTo("ha");
        assertThat(result.items()).extracting(CompletionItem::insertText).containsExactly("half=");
    }

    // ---- JSON ----

    private LanguageSupport json() {
        return languages.forFile("/p/data/demo/function/x.json");
    }

    private List<Diagnostic> jsonProblems(String text) {
        return json().diagnose(text);
    }

    @Test
    void jsonBlockStateProperties() {
        assertThat(jsonProblems("{\"Name\": \"minecraft:oak_stairs\", \"Properties\": {\"facing\": \"north\"}}")).isEmpty();
        List<Diagnostic> problems = jsonProblems(
                "{\"Name\": \"minecraft:oak_stairs\", \"Properties\": {\"facin\": \"north\", \"half\": \"midle\"}}");
        assertThat(problems).extracting(Diagnostic::message)
                .anySatisfy(m -> assertThat(m).contains("did you mean 'facing'"))
                .anySatisfy(m -> assertThat(m).contains("does not take 'midle'"));
        assertThat(problems).allSatisfy(d -> assertThat(d.severity()).isEqualTo(Diagnostic.Severity.WARNING));
    }

    @Test
    void jsonLootConditionAndBlockPredicate() {
        assertThat(jsonProblems("{\"condition\": \"minecraft:block_state_property\", \"block\": \"minecraft:oak_log\","
                + " \"properties\": {\"axis\": \"q\"}}")).hasSize(1);
        assertThat(jsonProblems("{\"blocks\": \"minecraft:oak_log\", \"state\": {\"axis\": \"y\"}}")).isEmpty();
        assertThat(jsonProblems("{\"blocks\": \"minecraft:stone\", \"state\": {\"axis\": \"y\"}}")).hasSize(1);
    }

    @Test
    void jsonCompletesPropertiesAndValues() {
        String keys = "{\"Name\": \"minecraft:oak_stairs\", \"Properties\": {\"\"}}";
        int keyCaret = keys.indexOf("\"\"}") + 1;
        assertThat(json().complete(keys, keyCaret).items()).extracting(CompletionItem::label)
                .containsExactly("facing", "half", "waterlogged");
        String values = "{\"Name\": \"minecraft:oak_stairs\", \"Properties\": {\"half\": \"\"}}";
        int valueCaret = values.indexOf("\"\"}") + 1;
        assertThat(json().complete(values, valueCaret).items()).extracting(CompletionItem::label)
                .containsExactly("bottom", "top");
    }
}
