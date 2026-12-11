package com.asdrucorp.intellip.language;

import com.asdrucorp.intellip.language.argument.ArgumentTypeFactory;
import com.asdrucorp.intellip.language.argument.SelectorOptions;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** Entity selector options: the names the game registers, their values' completion, checks and links. */
class SelectorOptionsTest {

    private static final SelectorOptions READ = SelectorOptions.of(List.of("type", "tag", "predicate", "advancements",
            "limit", "scores", "nbt", "team"), Map.of("predicate", "minecraft:predicate"), true);

    private static final List<String> FILES = List.of(
            "demo/predicate/is_day.json",
            "demo/predicate/sneaking.json",
            "demo/advancement/root.json",
            "demo/tags/entity_type/undead.json",
            "demo/function/tick.mcfunction");

    /** The fallback grammar with {@code options} and the project's files. */
    private static LanguageSupport support(SelectorOptions options) {
        RegistryData registries = RegistryData.fromReport(FallbackGrammar.read("/minecraft/fallback/registries.json"));
        GameKnowledge game = GameKnowledge.EMPTY.withRegistries(registries)
                .withResources(new DataResources(FallbackGrammar.layout(), DataPackContents.EMPTY))
                .withSelectorOptions(options);
        CommandGrammar grammar = new CommandTreeLoader(new ArgumentTypeFactory(game))
                .load(FallbackGrammar.read("/minecraft/fallback/commands.json"), "test");
        return new Languages(grammar, game).withDataPackFiles(FILES).functions();
    }

    private static List<String> labels(LanguageSupport support, String text) {
        return support.complete(text, text.length()).items().stream().map(CompletionItem::label).toList();
    }

    @Test
    void predicateValuesCompleteFromTheProjectsPredicates() {
        LanguageSupport support = support(READ);

        assertThat(labels(support, "kill @e[predicate=")).contains("demo:is_day", "demo:sneaking");
        assertThat(labels(support, "kill @e[predicate=!demo:s")).containsExactly("demo:sneaking");
    }

    @Test
    void optionNamesComeFromTheGame() {
        assertThat(labels(support(READ), "kill @e[")).contains("predicate=", "advancements=", "team=")
                .doesNotContain("x_rotation=");
        assertThat(labels(support(SelectorOptions.EMPTY), "kill @e[")).contains("x_rotation=", "predicate=");
    }

    @Test
    void entityTypeTagsCompleteAndLink() {
        LanguageSupport support = support(READ);
        String line = "kill @e[type=#demo:undead]";

        assertThat(labels(support, "kill @e[type=#")).contains("#demo:undead");
        assertThat(support.linkAt(line, line.indexOf("undead"))).get()
                .extracting(DocumentLink::path).isEqualTo("demo/tags/entity_type/undead.json");
        assertThat(support.linkAt("kill @e[type=zombie]", 16)).isEmpty();
    }

    @Test
    void predicatesAndAdvancementsLink() {
        LanguageSupport support = support(READ);
        String predicate = "execute if entity @s[predicate=!demo:is_day] run say hi";
        String advancement = "kill @a[advancements={demo:root=true}]";

        assertThat(support.linkAt(predicate, predicate.indexOf("is_day"))).get()
                .extracting(DocumentLink::path).isEqualTo("demo/predicate/is_day.json");
        assertThat(support.linkAt(advancement, advancement.indexOf("root"))).get()
                .extracting(DocumentLink::path).isEqualTo("demo/advancement/root.json");
    }

    @Test
    void advancementsCompleteIdsThenTheirValue() {
        LanguageSupport support = support(READ);

        assertThat(labels(support, "kill @a[advancements={")).contains("demo:root");
        assertThat(labels(support, "kill @a[advancements={demo:root=")).contains("true", "false", "{");
        assertThat(labels(support, "kill @a[advancements={demo:root={crit=")).contains("true", "false");
    }

    @Test
    void negatingTheKeyIsAnError() {
        List<Diagnostic> problems = support(READ).diagnose("kill @s[!predicate=demo:is_day]");

        assertThat(problems).singleElement().satisfies(problem ->
                assertThat(problem.message()).contains("Unknown option '!predicate'"));
    }

    @Test
    void unknownOptionsAreErrorsOnlyWhenReadFromTheGame() {
        assertThat(support(READ).diagnose("kill @s[predicat=demo:is_day]")).singleElement().satisfies(problem ->
                assertThat(problem.message()).contains("Unknown option 'predicat'", "did you mean 'predicate'"));
        assertThat(support(SelectorOptions.EMPTY).diagnose("kill @s[future_option=1]")).isEmpty();
        assertThat(support(READ).diagnose("kill @s[limit]")).singleElement().satisfies(problem ->
                assertThat(problem.message()).contains("Expected value for option 'limit'"));
        assertThat(support(READ).diagnose("kill @e[type=zombie,tag=!boss,limit=1,predicate=demo:is_day]")).isEmpty();
    }
}
