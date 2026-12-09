package com.asdrucorp.intellip.language;

import com.asdrucorp.intellip.language.argument.ArgumentTypeFactory;
import com.asdrucorp.intellip.language.component.ComponentCompletion;
import com.asdrucorp.intellip.language.component.ComponentFixtures;
import com.asdrucorp.intellip.language.nbt.NbtCompletion;
import com.asdrucorp.intellip.language.symbol.SymbolUse;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** Text components in commands ({@code tellraw}, {@code scoreboard objectives add … <displayName>}). */
class TextComponentArgumentTest {

    private final Languages languages = commands(true);
    private final LanguageSupport support = languages.functions();

    private static Languages commands(boolean withComponents) {
        RegistryData registries = RegistryData.fromReport(FallbackGrammar.read("/minecraft/fallback/registries.json"));
        ArgumentTypeFactory factory = withComponents
                ? new ArgumentTypeFactory(GameKnowledge.EMPTY.withRegistries(registries)
                        .withComponents(ComponentFixtures.info()))
                : new ArgumentTypeFactory(GameKnowledge.EMPTY.withRegistries(registries));
        CommandGrammar grammar = new CommandTreeLoader(factory)
                .load(FallbackGrammar.read("/minecraft/fallback/commands.json"), "test");
        return new Languages(grammar, GameKnowledge.EMPTY
                .withResources(new DataResources(FallbackGrammar.layout(), DataPackContents.EMPTY)));
    }

    private List<Diagnostic> diagnose(String text) {
        return support.diagnose(text);
    }

    @Test
    void aComponentWithNoContentIsAnErrorOnItsUnknownKey() {
        String line = "tellraw @a {\"tesdaxt\": adsa}";
        List<Diagnostic> problems = diagnose(line);

        assertThat(problems).hasSize(1);
        assertThat(problems.getFirst().severity()).isEqualTo(Diagnostic.Severity.ERROR);
        assertThat(problems.getFirst().message()).contains("Unknown key 'tesdaxt'").contains("needs one of");
        assertThat(line.substring(problems.getFirst().start(), problems.getFirst().end())).isEqualTo("\"tesdaxt\"");
    }

    @Test
    void anObjectWithNoKeysLacksContentAsAWhole() {
        String line = "tellraw @a {}";
        List<Diagnostic> problems = diagnose(line);

        assertThat(problems).hasSize(1);
        assertThat(problems.getFirst().message()).contains("Not a text component");
        assertThat(line.substring(problems.getFirst().start(), problems.getFirst().end())).isEqualTo("{}");
    }

    @Test
    void aMisspelledStyleKeyOnlyWarns() {
        String line = "tellraw @a {\"text\":\"hi\",\"colr\":\"red\"}";
        List<Diagnostic> problems = diagnose(line);

        assertThat(problems).hasSize(1);
        assertThat(problems.getFirst().severity()).isEqualTo(Diagnostic.Severity.WARNING);
        assertThat(problems.getFirst().message()).contains("did you mean 'color'");
    }

    @Test
    void validComponentsGiveNothing() {
        for (String line : List.of(
                "tellraw @a \"hello\"",
                "tellraw @a {\"text\":\"hello\",\"color\":\"gold\",\"bold\":true}",
                "tellraw @a [\"\",{\"text\":\"a\"},{\"translate\":\"chat.type.text\",\"with\":[\"x\",\"y\"]}]",
                "tellraw @a {\"text\":\"go\",\"click_event\":{\"action\":\"run_command\",\"command\":\"/say hi\"},"
                        + "\"hover_event\":{\"action\":\"show_text\",\"value\":\"tip\"}}",
                "tellraw @a {\"score\":{\"name\":\"@s\",\"objective\":\"kills\"}}")) {
            assertThat(diagnose(line)).as(line).isEmpty();
        }
    }

    @Test
    void anUnknownEventActionIsAnErrorOnJustTheAction() {
        String line = "tellraw @a {\"text\":\"a\",\"click_event\":{\"action\":\"run_comand\",\"command\":\"x\"}}";
        List<Diagnostic> problems = diagnose(line);

        assertThat(problems).hasSize(1);
        assertThat(line.substring(problems.getFirst().start(), problems.getFirst().end())).isEqualTo("\"run_comand\"");
        assertThat(problems.getFirst().message()).contains("did you mean 'run_command'");
    }

    @Test
    void syntaxErrorsStillComeFromTheParser() {
        List<Diagnostic> problems = diagnose("tellraw @a {\"text\":}");

        assertThat(problems).hasSize(1);
        assertThat(problems.getFirst().severity()).isEqualTo(Diagnostic.Severity.ERROR);
    }

    @Test
    void withoutTheGamesCodecsComponentsAreNotChecked() {
        assertThat(commands(false).functions().diagnose("tellraw @a {\"tesdaxt\": adsa}")).isEmpty();
    }

    @Test
    void theDisplayNameOfAnObjectiveIsAComponentToo() {
        assertThat(diagnose("scoreboard objectives add kills dummy {\"text\":\"Kills\"}")).isEmpty();
        assertThat(diagnose("scoreboard objectives add kills dummy {\"nope\":1}")).anyMatch(
                d -> d.severity() == Diagnostic.Severity.ERROR);
    }

    // --- completion --------------------------------------------------------------------------------------------------

    private List<String> complete(String line) {
        return support.complete(line, line.length()).items().stream().map(CompletionItem::label).toList();
    }

    private List<String> inserted(String line) {
        return support.complete(line, line.length()).items().stream().map(CompletionItem::insertText).toList();
    }

    @Test
    void anEmptyComponentOffersItsBrackets() {
        assertThat(complete("tellraw @a ")).contains("{", "[");
        // a style (numberformat styled) is an object only
        assertThat(new ComponentCompletion(ComponentFixtures.info()).complete("", true, null).items())
                .extracting(NbtCompletion.Item::text).containsExactly("{");
    }

    @Test
    void keysOfAComponentAreCompleted() {
        assertThat(complete("tellraw @a {")).contains("text", "translate", "score", "extra", "color", "bold",
                "click_event", "type");
        assertThat(complete("tellraw @a {\"text\":\"a\",")).contains("extra", "color", "bold")
                .doesNotContain("text", "translate", "with");
        assertThat(complete("tellraw @a {\"translate\":\"a\",")).contains("with", "fallback").doesNotContain("translate");
        assertThat(complete("tellraw @a {\"text\":\"a\",\"co")).containsExactly("\"color");
        assertThat(complete("tellraw @a {text:\"a\",co")).containsExactly("color");
    }

    @Test
    void aTypedQuoteIsKeptAndNotClosedAgain() {
        assertThat(inserted("tellraw @a {\"co")).containsExactly("\"color");
        assertThat(inserted("tellraw @a {\"text\":\"a\",\"click_event\":{\"action\":\"ru")).containsExactly("\"run_command");
    }

    @Test
    void valuesOfAComponentAreCompleted() {
        assertThat(complete("tellraw @a {\"text\":\"a\",\"bold\":")).containsExactlyInAnyOrder("true", "false");
        assertThat(complete("tellraw @a {\"type\":")).contains("text", "translatable", "score", "nbt");
        assertThat(complete("tellraw @a {\"text\":\"a\",\"extra\":")).containsExactly("[");
        assertThat(complete("tellraw @a {\"text\":\"a\",\"extra\":[")).contains("{", "[");
        assertThat(complete("tellraw @a {\"text\":\"a\",\"click_event\":{\"action\":"))
                .containsExactlyInAnyOrder("open_url", "run_command", "show_dialog", "custom");
    }

    @Test
    void eventsCompleteTheFieldsOfTheirAction() {
        assertThat(complete("tellraw @a {\"text\":\"a\",\"click_event\":{")).containsExactly("action");
        assertThat(complete("tellraw @a {\"text\":\"a\",\"click_event\":{\"action\":\"run_command\","))
                .containsExactly("command");
        assertThat(complete("tellraw @a {\"text\":\"a\",\"hover_event\":{\"action\":\"show_text\",\"value\":{"))
                .contains("text", "color");
    }

    @Test
    void idsAreCompletedFromTheRegistryTheFieldReads() {
        assertThat(complete("tellraw @a {\"text\":\"a\",\"hover_event\":{\"action\":\"show_item\",\"id\":\"dia"))
                .contains("\"minecraft:diamond");
    }

    @Test
    void nestedComponentsAndRecordsComplete() {
        assertThat(complete("tellraw @a [\"\",{")).contains("text", "color");
        assertThat(complete("tellraw @a {\"score\":{")).containsExactly("name", "objective");
    }

    // --- links -------------------------------------------------------------------------------------------------------

    private LanguageSupport withProject() {
        return languages.withDataPackFiles(List.of("my_pack/function/greet.mcfunction", "my_pack/dialog/menu.json"))
                .functions();
    }

    @Test
    void aClickThatRunsAFunctionLinksToIt() {
        String line = "tellraw @a {\"text\":\"a\",\"click_event\":{\"action\":\"run_command\","
                + "\"command\":\"/function my_pack:greet\"}}";
        DocumentLink link = withProject().linkAt(line, line.indexOf("greet")).orElseThrow();
        assertThat(link.path()).isEqualTo("my_pack/function/greet.mcfunction");
        assertThat(line.substring(link.start(), link.end())).isEqualTo("my_pack:greet");
    }

    @Test
    void aClickCommandIsReadWithTheGrammar() {
        String line = "tellraw @a {\"text\":\"a\",\"click_event\":{\"action\":\"run_command\","
                + "\"command\":\"execute as @s run function my_pack:greet\"}}";
        assertThat(withProject().linkAt(line, line.indexOf("greet")).map(DocumentLink::path))
                .contains("my_pack/function/greet.mcfunction");
        String scores = "tellraw @a {\"text\":\"a\",\"click_event\":{\"action\":\"run_command\","
                + "\"command\":\"/scoreboard players set @s kills 1\"}}";
        assertThat(support.symbols(scores)).anySatisfy(use -> {
            assertThat(use.key().describe()).isEqualTo("objective 'kills'");
            assertThat(scores.substring(use.start(), use.end())).isEqualTo("kills");
        });
    }

    @Test
    void anIdTheComponentReadsLinksToTheProjectsFile() {
        String line = "tellraw @a {\"text\":\"a\",\"click_event\":{\"action\":\"show_dialog\","
                + "\"dialog\":\"my_pack:menu\"}}";
        assertThat(withProject().linkAt(line, line.indexOf("menu")).map(DocumentLink::path))
                .contains("my_pack/dialog/menu.json");
    }

    @Test
    void scoreObjectivesAndStoragesAreSymbols() {
        String line = "tellraw @a [{\"score\":{\"name\":\"@s\",\"objective\":\"kills\"}},"
                + "{\"nbt\":\"a\",\"storage\":\"my_pack:data\"}]";
        List<SymbolUse> uses = support.symbols(line);
        assertThat(uses).extracting(use -> use.key().describe())
                .contains("objective 'kills'", "storage 'my_pack:data'");
        assertThat(uses).allSatisfy(use -> assertThat(line.substring(use.start(), use.end())).doesNotContain("\""));
        assertThat(support.linkAt(line, line.indexOf("kills"))).isPresent();
    }
}
