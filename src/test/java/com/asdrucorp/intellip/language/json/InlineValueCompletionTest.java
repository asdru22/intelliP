package com.asdrucorp.intellip.language.json;

import com.asdrucorp.intellip.language.GameKnowledge;

import com.asdrucorp.intellip.language.CompletionItem;
import com.asdrucorp.intellip.language.CompletionResult;
import com.asdrucorp.intellip.language.Diagnostic;
import com.asdrucorp.intellip.language.DocumentLink;
import com.asdrucorp.intellip.language.FallbackGrammar;
import com.asdrucorp.intellip.language.LanguageSupport;
import com.asdrucorp.intellip.language.Languages;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Values of data pack files written inline in commands ({@code loot give @s loot {pools:[…]}}): the game's
 * {@code ResourceOrIdArgument} reads them as SNBT, the IDE completes them from the kind's JSON schema.
 */
class InlineValueCompletionTest {

    private final LanguageSupport support = VanillaSample.languages().functions();

    private List<String> inserts(String line) {
        return support.complete(line, line.length()).items().stream().map(CompletionItem::insertText).toList();
    }

    @Test
    void anEmptyArgumentOffersTheInlineFormNextToTheIds() {
        assertThat(inserts("loot give @s loot ")).contains("{", "minecraft:blocks/stone");
    }

    @Test
    void keysOfTheKindAreOfferedTheSnbtWay() {
        assertThat(inserts("loot give @s loot {")).contains("pools:", "type:");
        assertThat(inserts("loot give @s loot {type:\"minecraft:chest\", ")).contains("pools:").doesNotContain("type:");
    }

    @Test
    void nestedKeysAndValuesFollowTheSchema() {
        assertThat(inserts("loot give @s loot {pools:[{entries:[{type:\"minecraft:item\", name:"))
                .contains("\"minecraft:diamond\"");
        assertThat(inserts("loot give @s loot {pools:[{entries:[{type:\"minecraft:item\", functions:[{"))
                .contains("function:", "count:");
    }

    @Test
    void keysWrittenWithoutASpaceBeforeTheirValueAreStillKeys() {
        // the JSON parser alone reads 'rolls:1' as one word (resource locations have colons)
        assertThat(inserts("loot give @s loot {pools:[{rolls:1,")).contains("entries:").doesNotContain("rolls:");
        assertThat(inserts("loot give @s loot {type:'minecraft:chest',po")).containsExactly("pools:");
    }

    @Test
    void aSingleQuoteTypedIsKept() {
        String line = "loot give @s loot {pools:[{entries:[{type:'minecraft:item', name:'minecraft:dia";
        CompletionResult result = support.complete(line, line.length());
        assertThat(result.items()).extracting(CompletionItem::insertText).contains("minecraft:diamond'");
        assertThat(line.substring(result.replaceStart())).isEqualTo("minecraft:dia");
    }

    @Test
    void predicatesInlineToo() {
        // no predicate in the sample: a kind without schema offers no inline form, and no error
        assertThat(inserts("execute if predicate ")).doesNotContain("{");
        assertThat(inserts("execute if predicate {")).isEmpty();
    }

    @Test
    void aValueTheSchemaRejectsIsAWarning() {
        String line = "loot give @s loot {pools:[{rolls:1,entries:[{type:\"minecraft:itm\"}]}]}";
        List<Diagnostic> problems = support.diagnose(line);
        assertThat(problems).hasSize(1);
        assertThat(problems.getFirst().severity()).isEqualTo(Diagnostic.Severity.WARNING);
        assertThat(line.substring(problems.getFirst().start(), problems.getFirst().end())).contains("minecraft:itm");
    }

    @Test
    void validInlineValuesGiveNoProblem() {
        assertThat(support.diagnose("loot give @s loot {type:'minecraft:chest',pools:[{rolls:1b,entries:[]}]}")).isEmpty();
        assertThat(support.diagnose("loot give @s loot minecraft:chests/dungeon")).isEmpty();
    }

    @Test
    void anSnbtSyntaxErrorIsAnError() {
        String line = "loot give @s loot {pools:,}";
        List<Diagnostic> problems = support.diagnose(line);
        assertThat(problems).extracting(Diagnostic::severity).containsExactly(Diagnostic.Severity.ERROR);
        assertThat(problems.getFirst().start()).isGreaterThan(line.indexOf('{'));
    }

    private static CodecType.Record record(String name, Map<String, CodecType> fields) {
        CodecType.Record record = new CodecType.Record(name);
        record.fields().putAll(fields);
        return record;
    }

    /** The parser's own codec (the game hands it to {@code ResourceOrIdArgument}) also reads a list; files do not. */
    @Test
    void aFormOnlyTheParsersCodecTakesCompletesFromIt() {
        CodecType.Record table = record("table", Map.of("type", new CodecType.Plain(Shape.STRING, false),
                "pools", new CodecType.ListOf(record("pool", Map.of("rolls", new CodecType.Plain(Shape.NUMBER, false))))));
        JsonSchemaBuilder builder = new JsonSchemaBuilder(FallbackGrammar.layout());
        VanillaSample.FILES.forEach((path, json) -> builder.add(path, JsonParser.parseString(json)));
        builder.addCodecs(List.of(), Map.of(JsonSchema.argumentKind("minecraft:loot_table"),
                CodecType.union(List.of(table, new CodecType.ListOf(table)))));
        builder.addArgumentKinds(Map.of("minecraft:loot_table", "minecraft:loot_table"));
        JsonSchema schema = builder.build(VanillaSample.REGISTRIES, VanillaSample.RESOURCES);
        assertThat(schema.root(JsonSchema.argumentKind("minecraft:loot_table"))).isNotNull();
        LanguageSupport lists = new Languages(FallbackGrammar.grammar(), GameKnowledge.EMPTY
                .withRegistries(VanillaSample.REGISTRIES).withSchema(schema)
                .withResources(VanillaSample.RESOURCES)).functions();
        String line = "loot give @s loot [{";
        assertThat(lists.complete(line, line.length()).items()).extracting(CompletionItem::insertText)
                .contains("pools:", "type:");
        // the object form still comes from the files' schema, learned from vanilla
        line = "loot give @s loot {pools:[{entries:[{type:\"minecraft:item\", name:";
        assertThat(lists.complete(line, line.length()).items()).extracting(CompletionItem::insertText)
                .contains("\"minecraft:diamond\"");
        assertThat(support.complete("loot give @s loot [{", 20).items()).isEmpty();
        // nothing typed yet in the list: its element starts with a brace
        assertThat(lists.complete("loot give @s loot [", 19).items()).extracting(CompletionItem::insertText)
                .containsExactly("{");
    }

    /** A parser codec taking only forms the kind's files take, or of no known kind, is not kept: the kind's root serves. */
    @Test
    void argumentRootsAddingNoFormAreDropped() {
        CodecType.Record table = record("table", Map.of("type", new CodecType.Plain(Shape.STRING, false)));
        JsonSchemaBuilder builder = new JsonSchemaBuilder(FallbackGrammar.layout());
        VanillaSample.FILES.forEach((path, json) -> builder.add(path, JsonParser.parseString(json)));
        builder.addCodecs(List.of(), Map.of(JsonSchema.argumentKind("minecraft:loot_table"), table,
                JsonSchema.argumentKind("minecraft:component"), table));
        builder.addArgumentKinds(Map.of("minecraft:loot_table", "minecraft:loot_table"));
        JsonSchema schema = builder.build(VanillaSample.REGISTRIES, VanillaSample.RESOURCES);
        assertThat(schema.root(JsonSchema.argumentKind("minecraft:loot_table"))).isNull();
        assertThat(schema.root(JsonSchema.argumentKind("minecraft:component"))).isNull();
        assertThat(schema.root("minecraft:loot_table")).isNotNull();
    }

    @Test
    void anEmptyValueOffersACompoundOrListWhereTheSchemaTakesOne() {
        assertThat(inserts("loot give @s loot {pools:")).contains("[");
        assertThat(inserts("loot give @s loot {pools:[")).containsExactly("{");
        assertThat(inserts("loot give @s loot {pools:[{rolls:")).doesNotContain("[");
    }

    @Test
    void idsInsideInlineValuesLink() {
        CodecType.Record entry = record("entry", Map.of("type", new CodecType.Plain(Shape.STRING, false),
                "name", new CodecType.Ref("minecraft:item", false)));
        CodecType.Record pool = record("pool", Map.of("entries", new CodecType.ListOf(entry),
                "rolls", new CodecType.Plain(Shape.NUMBER, false), "fallback", new CodecType.Ref("minecraft:loot_table", false)));
        CodecType.Record table = record("table", Map.of("pools", new CodecType.ListOf(pool)));
        JsonSchemaBuilder builder = new JsonSchemaBuilder(FallbackGrammar.layout());
        VanillaSample.FILES.forEach((path, json) -> builder.add(path, JsonParser.parseString(json)));
        builder.addCodecs(List.of(table, pool, entry), Map.of("minecraft:loot_table", table));
        JsonSchema schema = builder.build(VanillaSample.REGISTRIES, VanillaSample.RESOURCES);
        LanguageSupport project = new Languages(FallbackGrammar.grammar(), GameKnowledge.EMPTY
                .withRegistries(VanillaSample.REGISTRIES).withSchema(schema).withResources(VanillaSample.RESOURCES))
                .withDataPackFiles(List.of("demo/loot_table/chest.json")).functions();
        String line = "loot give @s loot {pools:[{rolls:1,fallback:'demo:chest',entries:[]}]}";
        var link = project.linkAt(line, line.indexOf("demo:chest") + 2);
        assertThat(link).isPresent();
        assertThat(link.get().path()).isEqualTo("demo/loot_table/chest.json");
        assertThat(line.substring(link.get().start(), link.get().end())).contains("demo:chest");
        // a translation key, anywhere a text component goes
        line = "loot give @s loot {pools:[{entries:[{type:'minecraft:item',name:'minecraft:stone',"
                + "functions:[{function:'minecraft:set_name',name:{translate:'item.demo.wand'}}]}]}]}";
        var translation = project.linkAt(line, line.indexOf("item.demo.wand") + 1);
        assertThat(translation).isPresent();
        assertThat(translation.get().root()).isEqualTo(DocumentLink.Root.TRANSLATION);
        assertThat(translation.get().path()).isEqualTo("item.demo.wand");
    }
}
