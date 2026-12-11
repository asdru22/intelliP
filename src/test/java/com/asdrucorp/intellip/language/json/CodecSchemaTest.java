package com.asdrucorp.intellip.language.json;

import com.asdrucorp.intellip.language.GameKnowledge;

import static java.util.Objects.requireNonNull;
import com.asdrucorp.intellip.language.CompletionItem;
import com.asdrucorp.intellip.language.Diagnostic;
import com.asdrucorp.intellip.language.DocumentLink;
import com.asdrucorp.intellip.language.FallbackGrammar;
import com.asdrucorp.intellip.language.LanguageSupport;
import com.asdrucorp.intellip.language.Languages;
import com.asdrucorp.intellip.language.symbol.ProjectSymbols;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.io.StringReader;
import java.io.StringWriter;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** The game's codecs ({@link CodecType}) laid over the learned vanilla shapes. */
class CodecSchemaTest {

    private static final String ADVANCEMENT = "/p/data/demo/advancement/quest.json";

    private static CodecType.Record record(String name, Map<String, CodecType> fields) {
        CodecType.Record record = new CodecType.Record(name);
        record.fields().putAll(fields);
        return record;
    }

    private static final CodecType.Record REWARDS = record("rewards", Map.of(
            "experience", new CodecType.Plain(Shape.NUMBER, false),
            "recipes", new CodecType.ListOf(new CodecType.Ref("minecraft:recipe", false)),
            "function", new CodecType.Ref("function", false)));

    private static final CodecType.Record ADVANCEMENT_CODEC = record("advancement", Map.of(
            "parent", new CodecType.Plain(Shape.STRING, true),
            "display", CodecType.UNKNOWN,
            "criteria", new CodecType.MapOf(CodecType.UNKNOWN),
            "requirements", new CodecType.ListOf(new CodecType.ListOf(new CodecType.Plain(Shape.STRING, false))),
            "rewards", REWARDS));

    private static final CodecType.Record SHAPED = record("shaped", Map.of(
            "category", new CodecType.Plain(Shape.STRING, false),
            "group", new CodecType.Plain(Shape.STRING, false),
            "key", new CodecType.MapOf(new CodecType.Ref("minecraft:item", true)),
            "pattern", new CodecType.ListOf(new CodecType.Plain(Shape.STRING, false)),
            "result", CodecType.UNKNOWN,
            "show_notification", new CodecType.Plain(Shape.BOOLEAN, false)));

    private static JsonSchema schema() {
        JsonSchemaBuilder builder = new JsonSchemaBuilder(FallbackGrammar.layout());
        VanillaSample.FILES.forEach((path, json) -> builder.add(path, JsonParser.parseString(json)));
        builder.addCodecs(List.of(REWARDS, ADVANCEMENT_CODEC, SHAPED), Map.of("minecraft:advancement", ADVANCEMENT_CODEC));
        return builder.build(VanillaSample.REGISTRIES, VanillaSample.RESOURCES);
    }

    private static final CodecType.Record STACK = record("stack", Map.of(
            "id", new CodecType.Ref("minecraft:item", true),
            "count", new CodecType.Plain(Shape.NUMBER, false),
            "components", new CodecType.MapOf(new CodecType.Ref("minecraft:data_component_type", true))));

    private static final CodecType.Record SHAPED_WITH_STACK = record("shaped", Map.of(
            "category", new CodecType.Plain(Shape.STRING, false),
            "key", new CodecType.MapOf(new CodecType.Ref("minecraft:item", true)),
            "pattern", new CodecType.ListOf(new CodecType.Plain(Shape.STRING, false)),
            "result", STACK,
            "show_notification", new CodecType.Plain(Shape.BOOLEAN, false)));

    /**
     * Regression: components were merged only into {@code components} objects vanilla itself wrote, so a recipe result
     * (which no vanilla recipe gives components) had none. Every position the codecs know holds components must have them.
     */
    @Test
    void componentsOfAPositionOnlyTheCodecKnowsAreCompleted() {
        JsonSchemaBuilder builder = new JsonSchemaBuilder(FallbackGrammar.layout());
        VanillaSample.FILES.forEach((path, json) -> builder.add(path, JsonParser.parseString(json)));
        VanillaSample.ITEM_COMPONENTS.forEach(components -> builder.addItemComponents(JsonParser.parseString(components)));
        builder.addCodecs(List.of(STACK, SHAPED_WITH_STACK), Map.of());
        JsonSchema schema = builder.build(VanillaSample.REGISTRIES, VanillaSample.RESOURCES);

        Shape components = schema.root("minecraft:recipe").variants().get("type=minecraft:crafting_shaped").fields()
                .get("result").fields().get("components");

        assertThat(components).isNotNull();
        assertThat(components.has(Shape.OBJECT)).isTrue();
        assertThat(components.fields()).containsKeys("minecraft:item_model", "minecraft:max_stack_size");
    }

    /** Regression: an entity predicate is {@code Codec.dispatchedMap(subPredicateTypes, …)}, read as one id. */
    @Test
    void objectsKeyedByARegistryOfferTheEntriesOfThatRegistry() {
        CodecType.Record parent = record("damage", Map.of(
                "source_entity", new CodecType.KeyedMap(new CodecType.Ref("minecraft:entity_sub_predicate_type", false))));
        CodecType.Record flags = record("flags", Map.of("is_baby", new CodecType.Plain(Shape.BOOLEAN, false)));
        JsonSchemaBuilder builder = new JsonSchemaBuilder(FallbackGrammar.layout());
        VanillaSample.FILES.forEach((path, json) -> builder.add(path, JsonParser.parseString(json)));
        builder.addCodecs(List.of(parent), Map.of("minecraft:advancement", parent),
                Map.of("minecraft:entity_sub_predicate_type", Map.of("minecraft:flags", flags)));
        JsonSchema schema = builder.build(VanillaSample.REGISTRIES, VanillaSample.RESOURCES);

        Shape source = schema.root("minecraft:advancement").fields().get("source_entity");

        assertThat(source.has(Shape.OBJECT)).isTrue();
        assertThat(source.fields().get("minecraft:flags").fields()).containsKey("is_baby");
    }

    /**
     * Regression: equipment {@code slot_drop_chances} is a number or a map of slots; vanilla writes only the number, and
     * the object form completed nothing.
     */
    @Test
    void theObjectFormOfAnEitherVanillaWritesAsAScalarCompletesToo() {
        CodecType frameObject = record("frame object", Map.of("style", new CodecType.Plain(Shape.STRING, false)));
        CodecType.Record display = record("display", Map.of(
                "frame", new CodecType.Union(List.of(new CodecType.Plain(Shape.STRING, false), frameObject))));
        CodecType.Record root = record("advancement", Map.of("display", display));
        JsonSchemaBuilder builder = new JsonSchemaBuilder(FallbackGrammar.layout());
        VanillaSample.FILES.forEach((path, json) -> builder.add(path, JsonParser.parseString(json)));
        builder.addCodecs(List.of(root, display), Map.of("minecraft:advancement", root));
        JsonSchema schema = builder.build(VanillaSample.REGISTRIES, VanillaSample.RESOURCES);

        Shape frame = schema.root("minecraft:advancement").fields().get("display").fields().get("frame");

        assertThat(frame.has(Shape.STRING)).isTrue();
        assertThat(frame.has(Shape.OBJECT)).isTrue();
        assertThat(frame.fields()).containsOnlyKeys("style");
    }

    @Test
    void fieldsVanillaNeverWritesComeFromTheCodec() {
        Shape rewards = schema().root("minecraft:advancement").fields().get("rewards");

        assertThat(rewards.fields()).containsOnlyKeys("experience", "recipes", "function");
        assertThat(rewards.fields().get("function").reference()).isEqualTo(new Reference("function", false, false, false));
        assertThat(rewards.fields().get("recipes").items().reference().id()).isEqualTo("minecraft:recipe");
        assertThat(rewards.fields().get("experience").types()).isEqualTo(Shape.NUMBER);
    }

    @Test
    void aRewardFunctionNobodyWroteYetStillLinksSoItCanBeCreated() {
        JsonLanguageSupport support = (JsonLanguageSupport) new Languages(FallbackGrammar.grammar(), GameKnowledge.EMPTY
                .withRegistries(VanillaSample.REGISTRIES).withSchema(schema())
                .withResources(VanillaSample.RESOURCES)).forFile(ADVANCEMENT);
        String text = "{\"rewards\": {\"function\": \"demo:nope\"}}";

        DocumentLink link = support.linkAt(text, text.indexOf("nope")).orElseThrow();
        assertThat(link.exists()).isFalse();
        assertThat(link.path()).isEqualTo("demo/function/nope.mcfunction");
        // the game's own functions and tags are never created
        String vanilla = text.replace("demo:nope", "minecraft:nope");
        assertThat(support.linkAt(vanilla, vanilla.indexOf("nope"))).isEmpty();
        String tag = text.replace("demo:nope", "#demo:nope");
        assertThat(support.linkAt(tag, tag.indexOf("nope"))).isEmpty();
    }

    @Test
    void aRewardFunctionNobodyWroteIsAWarning() {
        Languages languages = new Languages(FallbackGrammar.grammar(), GameKnowledge.EMPTY
                .withRegistries(VanillaSample.REGISTRIES).withSchema(schema())
                .withResources(VanillaSample.RESOURCES))
                .withSymbols(ProjectSymbols.of(List.of()))
                .withDataPackFiles(List.of("demo/function/real.mcfunction"));
        LanguageSupport support = languages.forFile(ADVANCEMENT);
        String text = "{\"rewards\": {\"function\": \"demo:nope\"}}";

        assertThat(support.diagnose(text)).singleElement().satisfies(diagnostic -> {
            assertThat(diagnostic.severity()).isEqualTo(Diagnostic.Severity.WARNING);
            assertThat(text.substring(diagnostic.start(), diagnostic.end())).isEqualTo("\"demo:nope\"");
        });
        assertThat(support.diagnose(text.replace("nope", "real"))).isEmpty();
        assertThat(support.diagnose(text.replace("demo:nope", "minecraft:nope"))).isEmpty();
    }

    @Test
    void plainIdsNamedAfterAKindNameIt() {
        // parent: Identifier.CODEC; vanilla's own parents already made it an advancement reference, which stays.
        assertThat(schema().root("minecraft:advancement").fields().get("parent").reference().id())
                .isEqualTo("minecraft:advancement");
    }

    @Test
    void objectsFindTheirRecordByTheirKeys() {
        Shape shaped = schema().root("minecraft:recipe").variants().get("type=minecraft:crafting_shaped");

        assertThat(shaped.fields()).containsKey("group");
        assertThat(shaped.fields().get("group").types()).isEqualTo(Shape.STRING);
        // What vanilla wrote is kept as learned.
        assertThat(shaped.fields().get("pattern").count()).isEqualTo(1);
    }

    @Test
    void theCodecSchemaSurvivesTheCache() throws Exception {
        StringWriter out = new StringWriter();
        JsonSchemaCodec.write(schema(), out);
        JsonSchema read = JsonSchemaCodec.read(new StringReader(out.toString())).orElseThrow();
        assertThat(read.root("minecraft:advancement").fields().get("rewards").fields().get("function").reference().id())
                .isEqualTo("function");
    }

    /** Item modifiers: no vanilla file in the sample, a dispatch over loot functions whose types the game registers. */
    private static JsonLanguageSupport itemModifier() {
        CodecType.Dispatch function = new CodecType.Dispatch("type", new CodecType.Ref("minecraft:loot_function_type", false));
        CodecType.Record setCount = record("set_count", Map.of("count", new CodecType.Plain(Shape.NUMBER, false),
                "add", new CodecType.Plain(Shape.BOOLEAN, false)));
        CodecType.Record sequence = record("sequence", Map.of("functions", new CodecType.ListOf(function)));
        JsonSchemaBuilder builder = new JsonSchemaBuilder(FallbackGrammar.layout());
        VanillaSample.FILES.forEach((path, json) -> builder.add(path, JsonParser.parseString(json)));
        builder.addCodecs(List.of(setCount, sequence), Map.of("minecraft:item_modifier", function),
                Map.of("minecraft:loot_function_type", Map.of(
                        "minecraft:set_count", setCount, "minecraft:enchant_randomly", sequence)));
        JsonSchema schema = builder.build(VanillaSample.REGISTRIES, VanillaSample.RESOURCES);
        return (JsonLanguageSupport) new Languages(FallbackGrammar.grammar(), GameKnowledge.EMPTY
                .withRegistries(VanillaSample.REGISTRIES).withSchema(schema)
                .withResources(VanillaSample.RESOURCES)).forFile("/p/data/demo/item_modifier/m.json");
    }

    @Test
    void typesResolveThroughTheGamesVariantTablesAtAnyDepth() {
        JsonLanguageSupport support = itemModifier();
        String text = "{\"type\": \"minecraft:enchant_randomly\", \"functions\": [{\"type\": \"minecraft:set_count\", \"|\"}]}";

        assertThat(labels(support, text)).containsExactlyInAnyOrder("count", "add");
        assertThat(labels(support, "{\"type\": \"minecraft:enchant_randomly\", \"functions\": [{\"type\": \"|\"}]}"))
                .contains("minecraft:set_count", "minecraft:enchant_randomly");
    }

    @Test
    void anUnknownTypeWhereTheGameDispatchesIsAWarning() {
        String text = "{\"type\": \"minecraft:enchant_randomly\", \"functions\": [{\"type\": \"minecraft:set_cuont\"}]}";

        assertThat(itemModifier().diagnose(text)).extracting(Diagnostic::message).containsExactly(
                "Unknown loot_function_type 'minecraft:set_cuont', did you mean 'minecraft:set_count'?");
        assertThat(itemModifier().diagnose(text.replace("set_cuont", "set_count"))).isEmpty();
    }

    /**
     * Rule tests: a dispatch on a key of its own ({@code predicate_type} in the game, {@code rule_type} here) whose
     * types the game registers, a type that names a tag without '#' ({@code TagKey.codec}).
     */
    private static JsonLanguageSupport ruleTests(String... projectFiles) {
        CodecType.Dispatch rule = new CodecType.Dispatch("rule_type", new CodecType.Ref("minecraft:rule_test", false));
        CodecType.Record tagMatch = record("tag_match", Map.of("tag", new CodecType.Ref("minecraft:block", false, true)));
        CodecType.Record blockMatch = record("block_match", Map.of("block", new CodecType.Ref("minecraft:block", false)));
        JsonSchemaBuilder builder = new JsonSchemaBuilder(FallbackGrammar.layout());
        builder.addCodecs(List.of(tagMatch, blockMatch), Map.of("minecraft:item_modifier", rule),
                Map.of("minecraft:rule_test", Map.of("minecraft:tag_match", tagMatch, "minecraft:block_match", blockMatch)));
        // learned after the codecs: split by the codec's own type key, so "note" stays with tag_match
        builder.add("minecraft/item_modifier/a.json", JsonParser.parseString(
                "{\"rule_type\": \"minecraft:tag_match\", \"tag\": \"minecraft:logs\", \"note\": 1}"));
        JsonSchema schema = builder.build(VanillaSample.REGISTRIES, VanillaSample.RESOURCES);
        return (JsonLanguageSupport) new Languages(FallbackGrammar.grammar(), GameKnowledge.EMPTY
                .withRegistries(VanillaSample.REGISTRIES).withSchema(schema).withResources(VanillaSample.RESOURCES))
                .withDataPackFiles(List.of(projectFiles))
                .forFile("/p/data/demo/item_modifier/m.json");
    }

    @Test
    void vanillaObjectsAreSplitByTheKeyTheGamesCodecDispatchesOn() {
        assertThat(labels(ruleTests(), "{\"rule_type\": \"minecraft:tag_match\", \"|\"}")).contains("tag", "note");
        assertThat(labels(ruleTests(), "{\"rule_type\": \"minecraft:block_match\", \"|\"}"))
                .contains("block").doesNotContain("note", "tag");
    }

    @Test
    void theTypeKeyAndItsValuesCompleteWhereTheGameDispatchesOnAKeyOfItsOwn() {
        // every other key written: the type key itself is still offered, and its value lists every type
        assertThat(labels(ruleTests(), "{\"|rule_type\": \"minecraft:block_match\", \"block\": \"x\"}")).contains("rule_type");
        assertThat(labels(ruleTests(), "{\"rule_type\": \"|minecraft:block_match\", \"block\": \"x\"}"))
                .contains("minecraft:tag_match", "minecraft:block_match");
    }

    @Test
    void tagsWrittenWithoutHashCompleteAndLinkAsTags() {
        assertThat(labels(ruleTests(), "{\"rule_type\": \"minecraft:tag_match\", \"tag\": \"|\"}"))
                .contains("minecraft:logs").noneMatch(label -> label.startsWith("#") || label.equals("minecraft:stone"));
        String text = "{\"rule_type\": \"minecraft:tag_match\", \"tag\": \"demo:ores\"}";
        assertThat(ruleTests("demo/tags/block/ores.json").linkAt(text, text.indexOf("ores")))
                .map(DocumentLink::path).contains("demo/tags/block/ores.json");
    }

    /**
     * What vanilla leaves empty or writes in one form only still gets what the codec reads: an empty list's element, an
     * empty map's value, map values written under free names, the other form of an either, a field whose codec is not
     * read (as a bare key).
     */
    private static Shape partlyWritten() {
        CodecType.Record occupant = record("occupant", Map.of("entity_data", new CodecType.Ref("minecraft:entity_type", false),
                "ticks", new CodecType.Plain(Shape.NUMBER, false)));
        CodecType.Record decoration = record("decoration", Map.of("x", new CodecType.Plain(Shape.NUMBER, false)));
        CodecType.Record texture = record("texture", Map.of("location", new CodecType.Plain(Shape.STRING, true)));
        CodecType.Record internal = record("internal", Map.of("width", new CodecType.Plain(Shape.NUMBER, false)));
        CodecType.Record preset = record("preset", Map.of("preset", new CodecType.Plain(Shape.STRING, true)));
        CodecType.Record direct = record("direct", Map.of("biomes", new CodecType.ListOf(new CodecType.Plain(Shape.NUMBER, false))));
        CodecType.Record root = record("root", Map.of(
                "bees", new CodecType.ListOf(occupant),
                "decorations", new CodecType.MapOf(decoration),
                "targets", new CodecType.MapOf(CodecType.union(List.of(texture, internal))),
                "source", CodecType.union(List.of(direct, preset)),
                "offset", CodecType.UNKNOWN));
        JsonSchemaBuilder builder = new JsonSchemaBuilder(FallbackGrammar.layout());
        builder.addCodecs(List.of(occupant, decoration, texture, internal, preset, direct, root),
                Map.of("minecraft:item_modifier", root));
        builder.add("minecraft/item_modifier/a.json", JsonParser.parseString("{\"bees\": [], \"decorations\": {},"
                + " \"targets\": {\"swap\": {}}, \"source\": {\"preset\": \"minecraft:overworld\"}}"));
        return builder.build(VanillaSample.REGISTRIES, VanillaSample.RESOURCES).root("minecraft:item_modifier");
    }

    @Test
    void emptyListsAndMapsGetWhatTheCodecReadsInThem() {
        Shape root = partlyWritten();

        assertThat(root.fields().get("bees").items().fields()).containsOnlyKeys("entity_data", "ticks");
        assertThat(root.fields().get("decorations").any().fields()).containsOnlyKeys("x");
    }

    @Test
    void mapValuesWrittenUnderFreeNamesAndOtherFormsGetTheirFields() {
        Shape root = partlyWritten();

        assertThat(root.fields().get("targets").fields().get("swap").fields()).containsOnlyKeys("location", "width");
        assertThat(root.fields().get("source").fields()).containsOnlyKeys("preset", "biomes");
        assertThat(root.fields().get("source").fields().get("biomes").items().types()).isEqualTo(Shape.NUMBER);
    }

    @Test
    void aFieldWhoseCodecIsNotReadIsStillAKey() {
        assertThat(partlyWritten().fields()).containsKey("offset");
    }

    /** A dispatched type registered with two forms: the variant vanilla wrote picks one, the other completes too. */
    @Test
    void aTypeRegisteredWithTwoFormsOffersBoth() {
        CodecType.Dispatch source = new CodecType.Dispatch("type", new CodecType.Ref("minecraft:worldgen/biome_source", false));
        CodecType.Record preset = record("preset", Map.of("preset", new CodecType.Plain(Shape.STRING, true)));
        CodecType.Record direct = record("direct", Map.of("biomes", new CodecType.ListOf(new CodecType.Plain(Shape.NUMBER, false))));
        JsonSchemaBuilder builder = new JsonSchemaBuilder(FallbackGrammar.layout());
        builder.addCodecs(List.of(preset, direct), Map.of("minecraft:item_modifier", source),
                Map.of("minecraft:worldgen/biome_source", Map.of("minecraft:multi_noise", CodecType.union(List.of(direct, preset)))));
        builder.add("minecraft/item_modifier/a.json", JsonParser.parseString(
                "{\"type\": \"minecraft:multi_noise\", \"preset\": \"minecraft:overworld\"}"));
        Shape root = builder.build(VanillaSample.REGISTRIES, VanillaSample.RESOURCES).root("minecraft:item_modifier");

        assertThat(root.variants().get("type=minecraft:multi_noise").fields()).containsKeys("preset", "biomes");
    }

    /** Regression: a default value shows only what some item has ({@code "potion_contents": {}}). */
    @Test
    void componentDefaultsGetEveryFieldOfTheComponentsCodec() {
        CodecType.Record contents = record("potion_contents", Map.of("potion", new CodecType.Ref("minecraft:potion", false),
                "custom_color", new CodecType.Plain(Shape.NUMBER, false)));
        CodecType.Record cooldown = record("use_cooldown", Map.of("seconds", new CodecType.Plain(Shape.NUMBER, false),
                "cooldown_group", new CodecType.Plain(Shape.STRING, true)));
        JsonSchemaBuilder builder = new JsonSchemaBuilder(FallbackGrammar.layout());
        VanillaSample.FILES.forEach((path, json) -> builder.add(path, JsonParser.parseString(json)));
        builder.addItemComponents(JsonParser.parseString(
                "{\"minecraft:potion_contents\": {}, \"minecraft:use_cooldown\": {\"seconds\": 1.0}}"));
        builder.addItemComponentCodecs(Map.of("potion_contents", contents, "use_cooldown", cooldown));
        builder.addCodecs(List.of(STACK, SHAPED_WITH_STACK), Map.of());
        JsonSchema schema = builder.build(VanillaSample.REGISTRIES, VanillaSample.RESOURCES);

        Shape components = schema.root("minecraft:recipe").variants().get("type=minecraft:crafting_shaped").fields()
                .get("result").fields().get("components");

        assertThat(components.fields().get("minecraft:potion_contents").fields()).containsKeys("potion", "custom_color");
        assertThat(components.fields().get("minecraft:use_cooldown").fields()).containsKeys("seconds", "cooldown_group");
    }

    @Test
    void variantTablesSurviveTheCache() throws Exception {
        JsonSchemaBuilder builder = new JsonSchemaBuilder(FallbackGrammar.layout());
        CodecType.Record setCount = record("set_count", Map.of("count", new CodecType.Plain(Shape.NUMBER, false)));
        builder.addCodecs(List.of(), Map.of(), Map.of("minecraft:loot_function_type", Map.of("minecraft:set_count", setCount)));
        StringWriter out = new StringWriter();
        JsonSchemaCodec.write(builder.build(VanillaSample.REGISTRIES, VanillaSample.RESOURCES), out);
        JsonSchema read = JsonSchemaCodec.read(new StringReader(out.toString())).orElseThrow();
        assertThat(requireNonNull(read.variant("minecraft:loot_function_type", "minecraft:set_count")).fields()).containsOnlyKeys("count");
    }

    private static List<String> labels(JsonLanguageSupport support, String text) {
        int caret = text.indexOf('|');
        return support.complete(text.replace("|", ""), caret).items().stream().map(CompletionItem::label).toList();
    }

    @Test
    void rewardFunctionsLinkAndComplete() {
        JsonLanguageSupport support = (JsonLanguageSupport) new Languages(FallbackGrammar.grammar(),
                GameKnowledge.EMPTY.withRegistries(VanillaSample.REGISTRIES).withSchema(schema())
                        .withResources(VanillaSample.RESOURCES))
                .withDataPackFiles(List.of("demo/function/reward.mcfunction")).forFile(ADVANCEMENT);
        String text = "{\"criteria\": {}, \"rewards\": {\"function\": \"demo:reward\"}}";

        assertThat(support.linkAt(text, text.indexOf("reward\""))).contains(new DocumentLink(
                text.indexOf("\"demo:reward\""), text.indexOf("\"demo:reward\"") + "\"demo:reward\"".length(),
                "demo:reward", "demo/function/reward.mcfunction"));

        String keys = "{\"rewards\": {\"";
        assertThat(support.complete(keys, keys.length()).items()).extracting(CompletionItem::label)
                .contains("function", "experience", "recipes");
        String value = "{\"rewards\": {\"function\": \"";
        assertThat(support.complete(value, value.length()).items()).extracting(CompletionItem::label)
                .contains("demo:reward");
    }
}
