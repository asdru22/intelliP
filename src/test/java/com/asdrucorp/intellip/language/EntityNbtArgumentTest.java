package com.asdrucorp.intellip.language;

import com.asdrucorp.intellip.language.argument.ArgumentTypeFactory;
import com.asdrucorp.intellip.language.component.ComponentFixtures;
import com.asdrucorp.intellip.language.nbt.NbtSchemaCodec;
import com.asdrucorp.intellip.language.nbt.NbtSchemas;
import com.asdrucorp.intellip.language.nbt.NbtType;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.StringReader;
import java.io.StringWriter;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** {@code summon zombie ~ ~ ~ {NoAI:1b}}, {@code data … entity}, {@code setblock … chest{…}}: entity and block entity NBT. */
class EntityNbtArgumentTest {

    private final Languages languages = commands(schemas());
    private final LanguageSupport support = languages.functions();

    private static NbtSchemas schemas() {
        NbtType.Compound zombie = new NbtType.Compound(true, true);
        zombie.put("NoAI", new NbtType.Scalar(NbtType.Kind.BOOLEAN, true));
        zombie.put("Health", new NbtType.Scalar(NbtType.Kind.FLOAT, true));
        zombie.put("CustomName", NbtType.TEXT);
        zombie.put("DeathLootTable", new NbtType.Ref("minecraft:loot_table"));
        NbtType.Compound brain = new NbtType.Compound(true, true);
        brain.put("memories", new NbtType.MapOf(NbtType.ANY));
        zombie.put("Brain", brain);
        zombie.put("id", new NbtType.Ref("minecraft:entity_type"));
        NbtType.Compound uuid = new NbtType.Compound(false, false);
        uuid.put("UUID", new NbtType.ListOf(new NbtType.Scalar(NbtType.Kind.NUMBER, false), false));
        zombie.put("leash", new NbtType.OneOf(List.of(uuid,
                new NbtType.ListOf(new NbtType.Scalar(NbtType.Kind.NUMBER, false), false))));
        NbtType.Compound state = new NbtType.Compound(false, false);
        state.put("id", new NbtType.Ref("minecraft:block"));
        zombie.put("DisplayState", new NbtType.OneOf(List.of(new NbtType.Ref("minecraft:block"), state)));
        NbtType.Compound passenger = new NbtType.Compound(true, true);
        passenger.dispatch(NbtType.Dispatch.ENTITY);
        zombie.put("Passengers", new NbtType.ListOf(passenger, true));
        zombie.putWritten("SelectedItem", NbtType.ANY);
        NbtType.Compound chest = new NbtType.Compound(true, true);
        chest.put("Items", new NbtType.ListOf(new NbtType.Compound(false, false), true));
        chest.put("LootTable", new NbtType.Ref("minecraft:loot_table"));
        return new NbtSchemas(Map.of("minecraft:zombie", zombie), Map.of("minecraft:chest", chest),
                Map.of("minecraft:chest", "minecraft:chest"));
    }

    private static Languages commands(NbtSchemas nbt) {
        RegistryData registries = RegistryData.fromReport(FallbackGrammar.read("/minecraft/fallback/registries.json"));
        ArgumentTypeFactory factory = new ArgumentTypeFactory(GameKnowledge.EMPTY.withRegistries(registries)
                .withComponents(ComponentFixtures.info()).withNbt(nbt));
        CommandGrammar grammar = new CommandTreeLoader(factory)
                .load(FallbackGrammar.read("/minecraft/fallback/commands.json"), "test");
        return new Languages(grammar, GameKnowledge.EMPTY
                .withResources(new DataResources(FallbackGrammar.layout(), DataPackContents.EMPTY)));
    }

    private List<Diagnostic> diagnose(String line) {
        return support.diagnose(line);
    }

    private List<String> complete(String line) {
        return support.complete(line, line.length()).items().stream().map(CompletionItem::label).toList();
    }

    @Test
    void idsTheGameReadsAreLinks() {
        LanguageSupport project = languages.withDataPackFiles(List.of("my_pack/loot_table/boss.json")).functions();
        String summon = "summon zombie ~ ~ ~ {DeathLootTable:\"my_pack:boss\"}";
        String block = "setblock ~ ~ ~ chest{LootTable:\"my_pack:boss\"}";

        assertThat(project.linkAt(summon, summon.indexOf("boss"))).map(DocumentLink::path)
                .contains("my_pack/loot_table/boss.json");
        assertThat(project.linkAt(block, block.indexOf("boss"))).map(DocumentLink::path)
                .contains("my_pack/loot_table/boss.json");
        assertThat(project.linkAt(summon, summon.indexOf("NoAI"))).isEmpty();
    }

    @Test
    void anUnknownKeyWarnsWithAHint() {
        String line = "summon zombie ~ ~ ~ {NoAi:1b}";
        List<Diagnostic> problems = diagnose(line);

        assertThat(problems).hasSize(1);
        assertThat(problems.getFirst().severity()).isEqualTo(Diagnostic.Severity.WARNING);
        assertThat(problems.getFirst().message()).contains("Unknown key 'NoAi' of minecraft:zombie")
                .contains("did you mean 'NoAI'");
        assertThat(line.substring(problems.getFirst().start(), problems.getFirst().end())).isEqualTo("NoAi");
    }

    @Test
    void validDataGivesNothing() {
        assertThat(diagnose("summon minecraft:zombie ~ ~ ~ {NoAI:1b,Health:20f,Brain:{memories:{}},CustomName:\"Bob\"}"))
                .isEmpty();
        assertThat(diagnose("summon zombie ~ ~ ~ {NoAI:true}")).isEmpty();
    }

    @Test
    void aValueOfTheWrongKindWarns() {
        String line = "summon zombie ~ ~ ~ {NoAI:\"yes\"}";
        List<Diagnostic> problems = diagnose(line);

        assertThat(problems).singleElement().satisfies(problem -> {
            assertThat(problem.message()).contains("Expected a boolean");
            assertThat(line.substring(problem.start(), problem.end())).isEqualTo("\"yes\"");
        });
        assertThat(diagnose("summon zombie ~ ~ ~ {Brain:1}").getFirst().message()).contains("Expected a compound");
    }

    @Test
    void aKeyTheGameOnlySavesWarns() {
        assertThat(diagnose("summon zombie ~ ~ ~ {SelectedItem:{}}").getFirst().message())
                .contains("saved by the game but never read");
    }

    @Test
    void passengersAreCheckedAsTheEntityTheirIdNames() {
        assertThat(diagnose("summon zombie ~ ~ ~ {Passengers:[{id:\"minecraft:zombie\",NoAi:1b}]}"))
                .singleElement().satisfies(problem -> assertThat(problem.message()).contains("did you mean 'NoAI'"));
        // an entity the IDE has no data for is not checked
        assertThat(diagnose("summon zombie ~ ~ ~ {Passengers:[{id:\"minecraft:pig\",Anything:1b}]}")).isEmpty();
    }

    @Test
    void textComponentsAreCheckedAsWarnings() {
        assertThat(diagnose("summon zombie ~ ~ ~ {CustomName:{\"tesdaxt\":1}}"))
                .singleElement().satisfies(problem -> assertThat(problem.severity()).isEqualTo(Diagnostic.Severity.WARNING));
    }

    @Test
    void entitiesWithoutDataAreNotChecked() {
        assertThat(diagnose("summon creeper ~ ~ ~ {Anything:1b}")).isEmpty();
        assertThat(diagnose("function my_pack:macro {NoAi:1}")).isEmpty();
    }

    @Test
    void theTargetOfDataCommandsComesFromTheSelector() {
        assertThat(diagnose("data merge entity @e[type=zombie,limit=1] {NoAi:1b}")).hasSize(1);
        assertThat(diagnose("data merge entity @e[type=!zombie,limit=1] {NoAi:1b}")).isEmpty();
        assertThat(diagnose("data merge entity @s {NoAi:1b}")).isEmpty();
    }

    @Test
    void pathKeysAreChecked() {
        String line = "data get entity @e[type=zombie,limit=1] Helth";
        assertThat(diagnose(line)).singleElement().satisfies(problem -> {
            assertThat(problem.message()).contains("did you mean 'Health'");
            assertThat(line.substring(problem.start(), problem.end())).isEqualTo("Helth");
        });
        assertThat(diagnose("data get entity @e[type=zombie,limit=1] Brain.memories")).isEmpty();
        assertThat(diagnose("data get entity @e[type=zombie,limit=1] SelectedItem")).isEmpty();
        assertThat(diagnose("data get entity @e[type=zombie,limit=1] Passengers[0].Anything")).isEmpty();
    }

    @Test
    void blockDataIsCheckedAgainstItsBlockEntity() {
        assertThat(diagnose("setblock ~ ~ ~ chest{Itemz:[]}")).singleElement()
                .satisfies(problem -> assertThat(problem.message()).contains("did you mean 'Items'"));
        assertThat(diagnose("setblock ~ ~ ~ minecraft:chest{Items:[],LootTable:\"a:b\"}")).isEmpty();
        assertThat(diagnose("setblock ~ ~ ~ stone{Anything:1}")).isEmpty();
    }

    @Test
    void keysAreCompletedWithTheirType() {
        String line = "summon zombie ~ ~ ~ {NoA";
        CompletionResult result = support.complete(line, line.length());

        assertThat(result.items()).singleElement().satisfies(item -> {
            assertThat(item.label()).isEqualTo("NoAI");
            assertThat(item.detail()).isEqualTo("boolean");
        });
        assertThat(result.replaceStart()).isEqualTo(line.length() - "NoA".length());
        assertThat(complete("summon zombie ~ ~ ~ {NoAI:1b,")).contains("Health", "Brain").doesNotContain("NoAI", "SelectedItem");
        assertThat(complete("summon zombie ~ ~ ~ {Brain:{")).containsExactly("memories");
        assertThat(complete("summon zombie ~ ~ ~ {Passengers:[{id:\"minecraft:zombie\",NoA")).containsExactly("NoAI");
    }

    @Test
    void valuesAreCompletedByType() {
        assertThat(complete("summon zombie ~ ~ ~ {NoAI:")).containsExactlyInAnyOrder("true", "false");
        assertThat(complete("summon zombie ~ ~ ~ {Brain:")).containsExactly("{");
    }

    @Test
    void idsTheGameReadsAreCompleted() {
        LanguageSupport project = languages.withDataPackFiles(List.of("my_pack/loot_table/boss.json")).functions();
        String summon = "summon zombie ~ ~ ~ {DeathLootTable:";
        String quoted = "summon zombie ~ ~ ~ {DeathLootTable:\"my";
        String block = "setblock ~ ~ ~ chest{LootTable:";

        assertThat(project.complete(summon, summon.length()).items()).extracting(CompletionItem::label)
                .contains("\"my_pack:boss\"");
        assertThat(project.complete(quoted, quoted.length()).items()).extracting(CompletionItem::label)
                .containsExactly("\"my_pack:boss");
        assertThat(project.complete(block, block.length()).items()).extracting(CompletionItem::label)
                .contains("\"my_pack:boss\"");
        assertThat(complete("summon zombie ~ ~ ~ {Passengers:[{id:")).contains("\"minecraft:zombie\"");
    }

    @Test
    void valuesTakingSeveralFormsCompleteAndCheckEach() {
        assertThat(complete("summon zombie ~ ~ ~ {leash:{")).containsExactly("UUID");
        assertThat(complete("summon zombie ~ ~ ~ {leash:")).contains("{", "[");
        assertThat(complete("summon zombie ~ ~ ~ {DisplayState:")).contains("{", "\"minecraft:stone\"");
        assertThat(complete("summon zombie ~ ~ ~ {DisplayState:{id:\"minecraft:st")).contains("\"minecraft:stone");
        assertThat(diagnose("summon zombie ~ ~ ~ {leash:[I;1,2,3],DisplayState:\"minecraft:stone\"}")).isEmpty();
        assertThat(diagnose("summon zombie ~ ~ ~ {leash:{UUID:[I;1,2,3,4]},DisplayState:{id:\"stone\"}}")).isEmpty();
        assertThat(diagnose("summon zombie ~ ~ ~ {leash:5b}")).isEmpty();
        assertThat(complete("data get entity @e[type=zombie,limit=1] leash.")).containsExactly("UUID");
    }

    @Test
    void severalFormsSurviveTheCache() throws IOException {
        StringWriter written = new StringWriter();
        NbtSchemaCodec.write(schemas(), written);
        NbtSchemas back = NbtSchemaCodec
                .read(new StringReader(written.toString())).orElseThrow();
        assertThat(back.entity("zombie").field("leash")).isInstanceOf(NbtType.OneOf.class);
        assertThat(back.entity("zombie").field("DisplayState").describe()).isEqualTo("minecraft:block id | compound");
    }

    @Test
    void pathsAndBlockDataAreCompleted() {
        assertThat(complete("data get entity @e[type=zombie,limit=1] Br")).containsExactly("Brain");
        assertThat(complete("data get entity @e[type=zombie,limit=1] Brain.")).containsExactly("memories");
        assertThat(complete("data get entity @e[type=zombie,limit=1] Sel")).containsExactly("SelectedItem");
        assertThat(complete("setblock ~ ~ ~ chest{It")).containsExactly("Items");
    }

    @Test
    void withoutTheGameNothingIsCheckedOrCompleted() {
        LanguageSupport plain = commands(NbtSchemas.EMPTY).functions();

        assertThat(plain.diagnose("summon zombie ~ ~ ~ {NoAi:1b}")).isEmpty();
        String line = "summon zombie ~ ~ ~ ";
        assertThat(plain.complete(line, line.length()).items()).extracting(CompletionItem::label).containsExactly("{");
    }

    @Test
    void textComponentsInNbtAreCompleted() {
        assertThat(complete("summon zombie ~ ~ ~ {CustomName:")).contains("{", "[");
        assertThat(complete("summon zombie ~ ~ ~ {CustomName:{")).contains("text", "translate", "color");
        assertThat(complete("summon zombie ~ ~ ~ {CustomName:{text:\"a\",bo")).containsExactly("bold");
        assertThat(complete("summon zombie ~ ~ ~ {NoAI:1b,CustomName:[{text:\"a\",click_event:{action:"))
                .contains("run_command", "open_url");
        assertThat(complete("data merge entity @e[type=zombie,limit=1] {CustomName:{")).contains("text");
    }
}
