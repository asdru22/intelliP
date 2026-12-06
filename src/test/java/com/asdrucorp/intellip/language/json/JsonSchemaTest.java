package com.asdrucorp.intellip.language.json;

import com.asdrucorp.intellip.language.FallbackGrammar;
import com.asdrucorp.intellip.language.RegistryData;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.StringReader;
import java.io.StringWriter;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class JsonSchemaTest {

    private final JsonSchema schema = VanillaSample.schema();

    @Test
    void filesAreGroupedByKindAndObjectsSplitByTheirType() {
        assertThat(schema.roots()).containsOnlyKeys("minecraft:loot_table", "minecraft:recipe", "minecraft:advancement",
                JsonSchema.ITEM_COMPONENTS);
        Shape lootTable = schema.root("minecraft:loot_table");
        assertThat(lootTable.variants()).containsOnlyKeys("type=minecraft:block", "type=minecraft:chest");

        Shape entries = lootTable.variants().get("type=minecraft:chest").fields().get("pools").items()
                .fields().get("entries").items();
        assertThat(entries.variants()).containsOnlyKeys("type=minecraft:item", "type=minecraft:empty");
        assertThat(entries.variants().get("type=minecraft:item").fields())
                .containsOnlyKeys("type", "name", "weight", "functions");
        assertThat(entries.variants().get("type=minecraft:empty").fields()).containsOnlyKeys("type", "weight");
    }

    @Test
    void stringsAreMatchedToTheRegistryTheyComeFrom() {
        Shape item = schema.root("minecraft:loot_table").variants().get("type=minecraft:chest").fields().get("pools")
                .items().fields().get("entries").items().variants().get("type=minecraft:item");

        assertThat(item.fields().get("name").reference())
                .isEqualTo(new Reference("minecraft:item", true, false, true));
        // The type key is matched on all the variants' types together.
        assertThat(item.fields().get("type").reference().id()).isEqualTo("minecraft:loot_pool_entry_type");
        assertThat(schema.root("minecraft:recipe").variants().get("type=minecraft:crafting_shaped").fields()
                .get("type").reference().id()).isEqualTo("minecraft:recipe_serializer");
    }

    @Test
    void dataPackResourcesAndTagsAreRecognized() {
        Shape parent = schema.root("minecraft:advancement").fields().get("parent");
        assertThat(parent.reference()).isEqualTo(new Reference("minecraft:advancement", false, false, false));

        Shape ingredients = schema.root("minecraft:recipe").variants().get("type=minecraft:crafting_shapeless")
                .fields().get("ingredients").items();
        assertThat(ingredients.reference().id()).isEqualTo("minecraft:item");
        assertThat(ingredients.reference().tags()).isTrue();
    }

    @Test
    void freeTextIsNoReference() {
        Shape frame = schema.root("minecraft:advancement").fields().get("display").fields().get("frame");
        assertThat(frame.reference()).isNull();
        assertThat(frame.strings()).containsExactlyInAnyOrder("task", "goal");
    }

    @Test
    void objectsKeyedByFreeNamesBecomeMaps() {
        JsonSchemaBuilder builder = new JsonSchemaBuilder(FallbackGrammar.layout());
        for (int i = 0; i < 60; i++) {
            builder.add("minecraft/advancement/a" + i + ".json", JsonParser.parseString(
                    "{\"criteria\": {\"name_" + i + "\": {\"trigger\": \"minecraft:tick\"}}}"));
        }
        Shape criteria = builder.build(VanillaSample.REGISTRIES, VanillaSample.RESOURCES)
                .root("minecraft:advancement").fields().get("criteria");

        assertThat(criteria.fields()).isEmpty();
        assertThat(criteria.any().variants()).containsOnlyKeys("trigger=minecraft:tick");
        assertThat(criteria.any().variants().get("trigger=minecraft:tick").fields().get("trigger").reference().id())
                .isEqualTo("minecraft:trigger_type");
    }

    @Test
    void variantsAreIndexedAcrossPositions() {
        assertThat(schema.variants("function=minecraft:set_count")).singleElement()
                .satisfies(shape -> assertThat(shape.fields()).containsKey("count"));
    }

    @Test
    void codecRoundTripsAndRejectsOtherFormats() throws IOException {
        StringWriter written = new StringWriter();
        JsonSchemaCodec.write(schema, written);

        JsonSchema read = JsonSchemaCodec.read(new StringReader(written.toString())).orElseThrow();
        StringWriter again = new StringWriter();
        JsonSchemaCodec.write(read, again);

        assertThat(again.toString()).isEqualTo(written.toString());
        assertThat(read.size()).isEqualTo(schema.size());
        assertThat(read.variants("type=minecraft:item")).isNotEmpty();
        assertThat(JsonSchemaCodec.read(new StringReader("{\"format\": 0, \"roots\": {}}"))).isEmpty();
    }

    @Test
    void componentsNoItemHasByDefaultAreKnownToo() {
        Map<String, List<String>> registries = new HashMap<>();
        for (String registry : List.of("minecraft:item", "minecraft:block", "minecraft:loot_pool_entry_type",
                "minecraft:loot_function_type", "minecraft:recipe_serializer", "minecraft:trigger_type")) {
            registries.put(registry, VanillaSample.REGISTRIES.entries(registry));
        }
        registries.put("minecraft:data_component_type", List.of("minecraft:item_model", "minecraft:custom_name",
                "minecraft:unbreakable", "minecraft:repair_with"));
        JsonSchemaBuilder builder = new JsonSchemaBuilder(FallbackGrammar.layout());
        VanillaSample.FILES.forEach((path, json) -> builder.add(path, JsonParser.parseString(json)));
        VanillaSample.ITEM_COMPONENTS.forEach(json -> builder.addItemComponents(JsonParser.parseString(json)));
        builder.addItemComponentCodecs(Map.of("custom_name", CodecType.TEXT,
                "unbreakable", new CodecType.Plain(Shape.OBJECT, false),
                "repair_with", new CodecType.Ref("minecraft:item", true)));
        JsonSchema built = builder.build(new RegistryData(registries), VanillaSample.RESOURCES);

        Shape components = built.root("minecraft:loot_table").variants().get("type=minecraft:chest").fields()
                .get("pools").items().fields().get("entries").items().variants().get("type=minecraft:item").fields()
                .get("functions").items().variants().get("function=minecraft:set_components").fields().get("components");
        assertThat(components.fields()).containsKeys("minecraft:item_model", "minecraft:custom_name",
                "minecraft:unbreakable", "minecraft:repair_with", "minecraft:max_damage");
        assertThat(components.fields().get("minecraft:unbreakable").has(Shape.OBJECT)).isTrue();
        // from a codec, but like the defaults never strict
        assertThat(components.fields().get("minecraft:repair_with").reference())
                .isEqualTo(new Reference("minecraft:item", true, true, false));
    }

    @Test
    void itemComponentsFromTheReportReachEveryComponentsObject() {
        Shape components = schema.root("minecraft:loot_table").variants().get("type=minecraft:chest").fields()
                .get("pools").items().fields().get("entries").items().variants().get("type=minecraft:item").fields()
                .get("functions").items().variants().get("function=minecraft:set_components").fields().get("components");

        assertThat(components.fields()).containsOnlyKeys("minecraft:trim", "minecraft:item_model",
                "minecraft:max_stack_size", "minecraft:max_damage");
        // Defaults show what a component looks like, not what it must be: never strict.
        assertThat(components.fields().get("minecraft:item_model").reference())
                .isEqualTo(new Reference("minecraft:item", true, false, false));
    }
}
