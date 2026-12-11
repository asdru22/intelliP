package com.asdrucorp.intellip.language;

import com.asdrucorp.intellip.language.json.JsonSchema;
import com.asdrucorp.intellip.language.json.JsonSchemaBuilder;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class LootTableFormatTest {

    private static final String CURRENT = """
            {"type": "minecraft:entity", "pools": [{"rolls": 1, "entries": [
              {"type": "minecraft:item", "name": "minecraft:rotten_flesh",
               "modifier": [{"type": "minecraft:set_count", "count": 2}]}]}]}""";

    private static final String LEGACY = """
            {"type": "minecraft:entity", "pools": [{"rolls": 1, "entries": [
              {"type": "minecraft:item", "name": "minecraft:rotten_flesh",
               "functions": [{"function": "minecraft:set_count", "count": 2}]}]}]}""";

    private static JsonSchema learned(String lootTable) {
        JsonSchemaBuilder builder = new JsonSchemaBuilder(FallbackGrammar.layout());
        builder.add("minecraft/loot_table/entities/zombie.json", JsonParser.parseString(lootTable));
        return builder.build(RegistryData.EMPTY, new DataResources(FallbackGrammar.layout(), DataPackContents.EMPTY));
    }

    @Test
    void readsTheKeysVanillaLootTablesUse() {
        assertThat(LootTableFormat.of(learned(CURRENT))).isEqualTo(LootTableFormat.CURRENT);
        assertThat(LootTableFormat.of(learned(LEGACY))).isEqualTo(LootTableFormat.LEGACY);
    }

    @Test
    void unknownSchemaGivesTheCurrentFormat() {
        assertThat(LootTableFormat.of(JsonSchema.EMPTY)).isEqualTo(LootTableFormat.CURRENT);
    }
}
