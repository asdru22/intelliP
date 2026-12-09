package com.asdrucorp.intellip.language.json;

import com.asdrucorp.intellip.language.GameKnowledge;

import com.asdrucorp.intellip.language.CompletionItem;
import com.asdrucorp.intellip.language.DataPackContents;
import com.asdrucorp.intellip.language.Diagnostic;
import com.asdrucorp.intellip.language.FallbackGrammar;
import com.asdrucorp.intellip.language.Languages;
import com.asdrucorp.intellip.language.BlockStates;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.io.StringReader;
import java.io.StringWriter;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** Ranges and enum names of the game's codecs, and the history of keys between two versions' schemas. */
class CodecConstraintTest {

    private static final String RECIPE = "/p/data/demo/recipe/sword.json";
    private static final String ADVANCEMENT = "/p/data/demo/advancement/quest.json";
    private static final List<String> CATEGORIES = List.of("building", "redstone", "equipment", "misc");

    private static CodecType.Record record(String name, Map<String, CodecType> fields) {
        CodecType.Record record = new CodecType.Record(name);
        record.fields().putAll(fields);
        return record;
    }

    private static CodecType.Record rewards(boolean withLoot) {
        CodecType.Record rewards = record("rewards", Map.of(
                "experience", CodecType.Plain.number(new NumberRange(true, 0.0, false, null, false)),
                "function", new CodecType.Ref("function", false)));
        if (withLoot) {
            rewards.fields().put("loot", new CodecType.ListOf(new CodecType.Ref("minecraft:loot_table", false)));
        }
        return rewards;
    }

    private static CodecType.Record advancement(CodecType.Record rewards) {
        return record("advancement", Map.of(
                "parent", new CodecType.Plain(Shape.STRING, true),
                "criteria", new CodecType.MapOf(CodecType.UNKNOWN),
                "rewards", rewards));
    }

    private static CodecType.Record shaped(List<String> categories) {
        return record("shaped", Map.of(
                "category", CodecType.Plain.names(categories),
                "key", new CodecType.MapOf(new CodecType.Ref("minecraft:item", true)),
                "pattern", new CodecType.ListOf(new CodecType.Plain(Shape.STRING, false)),
                "show_notification", new CodecType.Plain(Shape.BOOLEAN, false)));
    }

    private static JsonSchema schema(List<String> categories, boolean withLoot) {
        JsonSchemaBuilder builder = new JsonSchemaBuilder(FallbackGrammar.layout());
        VanillaSample.FILES.forEach((path, json) -> builder.add(path, JsonParser.parseString(json)));
        CodecType.Record advancement = advancement(rewards(withLoot));
        builder.addCodecs(List.of(advancement, shaped(categories)), Map.of("minecraft:advancement", advancement));
        return builder.build(VanillaSample.REGISTRIES, VanillaSample.RESOURCES);
    }

    private static JsonSchema schema() {
        return schema(CATEGORIES, true);
    }

    private static JsonLanguageSupport support(GameKnowledge game, String path) {
        return (JsonLanguageSupport) new Languages(FallbackGrammar.grammar(), game.withResources(VanillaSample.RESOURCES))
                .forFile(path);
    }

    private static JsonLanguageSupport support(String path) {
        return support(GameKnowledge.EMPTY.withRegistries(VanillaSample.REGISTRIES).withSchema(schema()), path);
    }

    private static Shape rewardsShape(JsonSchema schema) {
        return schema.root("minecraft:advancement").fields().get("rewards");
    }

    @Test
    void rangesAndNamesReachTheSchema() {
        JsonSchema schema = schema();

        // a field only the codec knows
        assertThat(rewardsShape(schema).fields().get("experience").range())
                .isEqualTo(new NumberRange(true, 0.0, false, null, false));
        // a field vanilla writes: the names come from the codec, not from what vanilla happens to use
        Shape category = schema.root("minecraft:recipe").variants().get("type=minecraft:crafting_shaped").fields()
                .get("category");
        assertThat(category.allowed()).containsExactlyElementsOf(CATEGORIES);
    }

    @Test
    void namesThatMissAVanillaValueAreNotTrusted() {
        Shape category = schema(List.of("building"), true).root("minecraft:recipe").variants()
                .get("type=minecraft:crafting_shaped").fields().get("category");

        // vanilla writes "equipment", so the names were misread: no check rather than a false warning
        assertThat(category.allowed()).isEmpty();
    }

    @Test
    void numbersOutOfRangeAndUnknownNamesWarn() {
        String text = """
                {"type": "minecraft:crafting_shaped", "category": "equipmnt", "pattern": ["X"],
                 "key": {"X": "minecraft:stick"}, "result": {"id": "minecraft:stick"}}""";
        List<Diagnostic> recipe = support(RECIPE).diagnose(text);
        assertThat(recipe).extracting(Diagnostic::message).containsExactly(
                "Unknown value 'equipmnt', expected one of building, redstone, equipment, misc; did you mean 'equipment'?");
        assertThat(recipe.getFirst().severity()).isEqualTo(Diagnostic.Severity.WARNING);

        String quest = "{\"criteria\": {}, \"rewards\": {\"experience\": -5}}";
        assertThat(support(ADVANCEMENT).diagnose(quest)).extracting(Diagnostic::message)
                .containsExactly("Value -5 is out of range: expected int ≥ 0");
        assertThat(support(ADVANCEMENT).diagnose("{\"criteria\": {}, \"rewards\": {\"experience\": 10}}")).isEmpty();
    }

    @Test
    void everyVanillaSampleFilePasses() {
        GameKnowledge game = GameKnowledge.EMPTY.withRegistries(VanillaSample.REGISTRIES)
                .withSchema(schema());
        VanillaSample.FILES.forEach((path, json) ->
                assertThat(support(game, "/p/data/" + path).diagnose(json)).as(path).isEmpty());
    }

    @Test
    void completionShowsRangesAndOffersEveryName() {
        String keys = "{\"rewards\": {\"";
        assertThat(support(ADVANCEMENT).complete(keys, keys.length()).items())
                .filteredOn(item -> item.label().equals("experience")).extracting(CompletionItem::detail)
                .containsExactly("int ≥ 0");

        String value = "{\"type\": \"minecraft:crafting_shaped\", \"category\": \"";
        assertThat(support(RECIPE).complete(value, value.length()).items()).extracting(CompletionItem::label)
                .containsExactlyInAnyOrderElementsOf(CATEGORIES);
    }

    @Test
    void rangesAndNamesSurviveTheCache() throws Exception {
        StringWriter out = new StringWriter();
        JsonSchemaCodec.write(schema(), out);
        JsonSchema read = JsonSchemaCodec.read(new StringReader(out.toString())).orElseThrow();

        assertThat(rewardsShape(read).fields().get("experience").range())
                .isEqualTo(new NumberRange(true, 0.0, false, null, false));
        assertThat(read.root("minecraft:recipe").variants().get("type=minecraft:crafting_shaped").fields()
                .get("category").allowed()).containsExactlyElementsOf(CATEGORIES);
    }

    @Test
    void keysAddedSinceTheOlderVersionAreMarked() {
        JsonSchema current = schema(CATEGORIES, true);
        SchemaHistory history = SchemaHistory.compare(current, "26.4", schema(CATEGORIES, false), "26.3");

        assertThat(history.added(rewardsShape(current))).containsExactly("loot");
        GameKnowledge game = GameKnowledge.EMPTY.withRegistries(VanillaSample.REGISTRIES)
                .withSchema(current).withHistory(history);
        String keys = "{\"rewards\": {\"";
        assertThat(support(game, ADVANCEMENT).complete(keys, keys.length()).items())
                .filteredOn(item -> item.label().equals("loot") || item.label().equals("function"))
                .extracting(CompletionItem::detail)
                .containsExactlyInAnyOrder("array · since 26.4", "string · function");
    }

    @Test
    void keysRemovedSinceTheOlderVersionWarn() {
        JsonSchema current = schema(CATEGORIES, false);
        SchemaHistory history = SchemaHistory.compare(current, "26.4", schema(CATEGORIES, true), "26.3");
        GameKnowledge game = GameKnowledge.EMPTY.withRegistries(VanillaSample.REGISTRIES)
                .withSchema(current).withHistory(history);

        String quest = "{\"criteria\": {}, \"rewards\": {\"loot\": []}}";
        assertThat(support(game, ADVANCEMENT).diagnose(quest)).extracting(Diagnostic::message)
                .containsExactly("'loot' was read in 26.3 but is not in 26.4");
        // without history an unknown key is left alone
        assertThat(support(GameKnowledge.EMPTY.withRegistries(VanillaSample.REGISTRIES)
                .withSchema(current), ADVANCEMENT).diagnose(quest)).isEmpty();
    }
}
