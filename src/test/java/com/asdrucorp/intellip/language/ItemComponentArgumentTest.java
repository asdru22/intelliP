package com.asdrucorp.intellip.language;

import com.asdrucorp.intellip.language.argument.ArgumentTypeFactory;
import com.asdrucorp.intellip.language.component.ComponentFixtures;
import com.asdrucorp.intellip.language.json.CodecType;
import com.asdrucorp.intellip.language.json.JsonResources;
import com.asdrucorp.intellip.language.json.JsonSchema;
import com.asdrucorp.intellip.language.json.JsonSchemaBuilder;
import com.asdrucorp.intellip.language.json.NumberRange;
import com.asdrucorp.intellip.language.json.Shape;
import com.asdrucorp.intellip.language.symbol.ProjectSymbols;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** {@code give @s diamond[custom_name=…]}: item component names and text-valued components. */
class ItemComponentArgumentTest {

    private static final JsonObject REPORT = JsonParser.parseString("""
            {"minecraft:item": {"entries": {"minecraft:diamond": {}}},
             "minecraft:data_component_type": {"entries": {"minecraft:custom_name": {}, "minecraft:item_name": {},
               "minecraft:lore": {}, "minecraft:damage": {}, "minecraft:glider": {}, "minecraft:max_stack_size": {},
               "minecraft:rarity": {}, "minecraft:use_cooldown": {}, "minecraft:container_loot": {}}},
             "minecraft:data_component_predicate_type": {"entries": {"minecraft:enchantments": {}}}}
            """).getAsJsonObject();

    private static final CodecType.Record USE_COOLDOWN = new CodecType.Record("use_cooldown");

    static {
        USE_COOLDOWN.fields().put("seconds", CodecType.Plain.number(new NumberRange(false, 0.0, true, null, false)));
    }

    private final LanguageSupport support = commands(true).functions();

    private static Languages commands(boolean withItems) {
        RegistryData registries = RegistryData.fromReport(REPORT);
        var info = ComponentFixtures.info();
        if (withItems) {
            info = info.withItems(Map.of("custom_name", CodecType.TEXT, "item_name", CodecType.TEXT,
                    "lore", new CodecType.ListOf(CodecType.TEXT), "damage", new CodecType.Plain(Shape.NUMBER, false),
                    "max_stack_size", CodecType.Plain.number(new NumberRange(true, 1.0, false, 99.0, false)),
                    "rarity", CodecType.Plain.names(List.of("common", "uncommon", "rare", "epic")),
                    "use_cooldown", USE_COOLDOWN));
        }
        ArgumentTypeFactory factory = new ArgumentTypeFactory(GameKnowledge.EMPTY.withRegistries(registries)
                .withComponents(info));
        CommandGrammar grammar = new CommandTreeLoader(factory)
                .load(FallbackGrammar.read("/minecraft/fallback/commands.json"), "test");
        return new Languages(grammar, GameKnowledge.EMPTY
                .withResources(new DataResources(FallbackGrammar.layout(), DataPackContents.EMPTY)));
    }

    private static String line(String item) {
        return "give @s " + item;
    }

    @Test
    void anUnknownComponentWarnsWithAHint() {
        String line = line("diamond[custom_nme={text:\"x\"}]");
        List<Diagnostic> problems = support.diagnose(line);

        assertThat(problems).hasSize(1);
        assertThat(problems.getFirst().severity()).isEqualTo(Diagnostic.Severity.WARNING);
        assertThat(problems.getFirst().message()).contains("Unknown item component 'custom_nme'")
                .contains("did you mean 'custom_name'");
        assertThat(line.substring(problems.getFirst().start(), problems.getFirst().end())).isEqualTo("custom_nme");
    }

    @Test
    void textValuesAreCheckedLikeComponents() {
        String line = line("diamond[custom_name={\"tesdaxt\":1}]");
        List<Diagnostic> problems = support.diagnose(line);

        assertThat(problems).hasSize(1);
        assertThat(problems.getFirst().severity()).isEqualTo(Diagnostic.Severity.WARNING);
        assertThat(problems.getFirst().message()).contains("Unknown key 'tesdaxt'");
    }

    @Test
    void loreChecksEveryLine() {
        List<Diagnostic> problems = support.diagnose(line("diamond[lore=[{text:\"a\"},{colr:\"red\",text:\"b\"}]]"));

        assertThat(problems).hasSize(1);
        assertThat(problems.getFirst().message()).contains("did you mean 'color'");
    }

    @Test
    void numbersOutOfTheCodecRangeWarn() {
        String line = line("diamond[max_stack_size=100]");
        List<Diagnostic> problems = support.diagnose(line);

        assertThat(problems).extracting(Diagnostic::message)
                .containsExactly("Value 100 is out of range: expected int 1..99");
        assertThat(problems.getFirst().severity()).isEqualTo(Diagnostic.Severity.WARNING);
        assertThat(line.substring(problems.getFirst().start(), problems.getFirst().end())).isEqualTo("100");
        // inside an object, by the codec's fields
        assertThat(support.diagnose(line("diamond[use_cooldown={seconds:0f}]"))).extracting(Diagnostic::message)
                .containsExactly("Value 0f is out of range: expected float > 0");
    }

    @Test
    void namesOutsideTheEnumWarn() {
        assertThat(support.diagnose(line("diamond[rarity=epik]"))).extracting(Diagnostic::message).containsExactly(
                "Unknown value 'epik', expected one of common, uncommon, rare, epic; did you mean 'epic'?");
    }

    @Test
    void validItemsGiveNothing() {
        for (String item : List.of(
                "diamond",
                "diamond[custom_name={text:\"Sword\",color:\"gold\"}]",
                "diamond[custom_name=\"plain, with comma\",damage=3]",
                "diamond[max_stack_size=99,rarity=epic,use_cooldown={seconds:0.5f}]",
                "diamond[max_stack_size=0x10]",
                "diamond[!lore,item_name='{\"text\":\"x\"}']",
                "diamond[minecraft:glider={}]",
                "diamond[mod:thing=1]",
                "diamond[lore=[\"a\",{text:\"b\"}],damage=1]")) {
            assertThat(support.diagnose(line(item))).as(item).isEmpty();
        }
    }

    @Test
    void anEntryAfterANestedCommaIsStillFound() {
        List<Diagnostic> problems = support.diagnose(line("diamond[custom_name={text:\"a\",bold:true},dmage=1]"));

        assertThat(problems).hasSize(1);
        assertThat(problems.getFirst().message()).contains("did you mean 'damage'");
    }

    @Test
    void withoutTheGamesComponentsNothingIsChecked() {
        LanguageSupport bare = new Languages(
                new CommandTreeLoader(new ArgumentTypeFactory(GameKnowledge.EMPTY
                        .withRegistries(RegistryData.fromReport(FallbackGrammar.read("/minecraft/fallback/registries.json")))))
                        .load(FallbackGrammar.read("/minecraft/fallback/commands.json"), "test"), GameKnowledge.EMPTY
                                .withResources(new DataResources(FallbackGrammar.layout(), DataPackContents.EMPTY))).functions();

        assertThat(bare.diagnose(line("diamond[whatever=1]"))).isEmpty();
    }

    @Test
    void namesCompleteInsideTheBrackets() {
        List<String> items = suggestions(line("diamond[cus"));

        assertThat(items).containsExactly("custom_name=");
        assertThat(suggestions(line("diamond[damage=1,"))).contains("custom_name=").doesNotContain("damage=");
        assertThat(suggestions(line("diamond[custom_name={text:\"a,b"))).isEmpty();
    }

    private List<String> suggestions(String text) {
        return support.complete(text, text.length()).items().stream().map(CompletionItem::label).toList();
    }

    @Test
    void textValuesOfComponentsAreCompleted() {
        assertThat(suggestions("give @s diamond[custom_name=")).contains("{", "[");
        assertThat(suggestions("give @s diamond[custom_name={")).contains("text", "translate", "color");
        assertThat(suggestions("give @s diamond[damage=1,custom_name={text:\"a\",bo")).containsExactly("bold");
        assertThat(suggestions("give @s diamond[lore=[{text:\"a\",")).contains("color").doesNotContain("text");
        assertThat(suggestions("give @s diamond[custom_name={text:\"a\"},")).contains("lore=", "damage=");
    }

    /** Values of other components complete and link by the JSON schema of item components, learned from their codecs. */
    @Test
    void valuesOfComponentsCompleteAndLinkByTheirCodec() {
        CodecType.Record loot = new CodecType.Record("container_loot");
        loot.fields().put("loot_table", new CodecType.Ref("minecraft:loot_table", false));
        loot.fields().put("seed", new CodecType.Plain(Shape.NUMBER, false));
        Map<String, CodecType> codecs = Map.of("use_cooldown", USE_COOLDOWN, "container_loot", loot,
                "rarity", CodecType.Plain.names(List.of("common", "uncommon", "rare", "epic")));
        RegistryData registries = RegistryData.fromReport(REPORT);
        JsonSchemaBuilder builder =
                new JsonSchemaBuilder(FallbackGrammar.layout());
        builder.addItemComponentCodecs(codecs);
        var schema = builder.build(registries, new DataResources(FallbackGrammar.layout(), DataPackContents.EMPTY));
        ArgumentTypeFactory factory = new ArgumentTypeFactory(GameKnowledge.EMPTY.withRegistries(registries)
                .withComponents(ComponentFixtures.info().withItems(codecs)));
        CommandGrammar grammar = new CommandTreeLoader(factory)
                .load(FallbackGrammar.read("/minecraft/fallback/commands.json"), "test");
        LanguageSupport items = new Languages(grammar,
                GameKnowledge.EMPTY.withRegistries(registries).withSchema(schema)
                        .withResources(new DataResources(FallbackGrammar.layout(), DataPackContents.EMPTY)))
                .withDataPackFiles(List.of("demo/loot_table/chest.json")).functions();

        String line = line("diamond[rarity=rare,use_cooldown={");
        assertThat(items.complete(line, line.length()).items()).extracting(CompletionItem::insertText).contains("seconds:");
        line = line("diamond[minecraft:container_loot={seed:1,");
        assertThat(items.complete(line, line.length()).items()).extracting(CompletionItem::insertText)
                .containsExactly("loot_table:");
        line = line("diamond[use_cooldown={seconds:1f},rarity=");
        CompletionResult result = items.complete(line, line.length());
        assertThat(result.items()).extracting(CompletionItem::insertText).contains("\"epic\"");
        assertThat(result.replaceStart()).isEqualTo(line.length());

        line = line("diamond[rarity=rare,minecraft:container_loot={\"loot_table\":\"demo:chest\"}]");
        var link = items.linkAt(line, line.indexOf("demo:chest") + 2);
        assertThat(link).isPresent();
        assertThat(link.get().path()).isEqualTo("demo/loot_table/chest.json");
        assertThat(line.substring(link.get().start(), link.get().end())).contains("demo:chest");
    }

    /** A text's {@code translate} offers vanilla's keys and the project's, in tellraw and in item components alike. */
    @Test
    void translateOffersTheTranslationKeys() {
        RegistryData registries = RegistryData.fromReport(REPORT);
        ArgumentTypeFactory factory = new ArgumentTypeFactory(GameKnowledge.EMPTY.withRegistries(registries)
                .withComponents(ComponentFixtures.info().withItems(Map.of("item_name", CodecType.TEXT))));
        CommandGrammar grammar = new CommandTreeLoader(factory)
                .load(FallbackGrammar.read("/minecraft/fallback/commands.json"), "test");
        LanguageSupport keys = new Languages(grammar,
                GameKnowledge.EMPTY.withRegistries(registries)
                        .withTranslations(List.of("item.minecraft.diamond"))
                        .withResources(new DataResources(FallbackGrammar.layout(), DataPackContents.EMPTY)))
                .withSymbols(ProjectSymbols.of(List.of())
                        .withTranslations(List.of("item.demo.wand"))).functions();
        for (String line : List.of("tellraw @s {translate:\"", "give @s diamond[item_name={translate:'")) {
            // the word keeps the quote typed before it
            assertThat(keys.complete(line, line.length()).items()).as(line)
                    .extracting(item -> item.label().replaceAll("^[\"']", ""))
                    .contains("item.minecraft.diamond", "item.demo.wand");
        }
    }
}
