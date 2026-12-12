package com.asdrucorp.intellip.project;

import com.asdrucorp.intellip.language.DataPackLayout;
import com.asdrucorp.intellip.language.LootTableFormat;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class ItemBoilerplateTest {

    private final ItemBoilerplate item = ItemBoilerplate.of("brt:minigun", "poisonous_potato", "Minigun", List.of());

    @Test
    void checksIds() {
        assertThat(ItemBoilerplate.idProblem("brt:minigun")).isEmpty();
        assertThat(ItemBoilerplate.idProblem("brt:weapons/minigun")).isEmpty();
        assertThat(ItemBoilerplate.idProblem("minigun")).isPresent();
        assertThat(ItemBoilerplate.idProblem("brt:")).isPresent();
        assertThat(ItemBoilerplate.idProblem("brt:Minigun")).isPresent();
        assertThat(ItemBoilerplate.idProblem("brt:a//b")).isPresent();
        assertThat(ItemBoilerplate.idProblem("minecraft:stick")).isPresent();
    }

    @Test
    void namesItsKeysAndIds() {
        assertThat(item.baseItem()).isEqualTo("minecraft:poisonous_potato");
        assertThat(item.translationKey()).isEqualTo("item.brt.minigun");
        assertThat(item.lootTableId()).isEqualTo("brt:items/minigun");
        assertThat(ItemBoilerplate.of("brt:guns/minigun", "stick", "M", List.of()).translationKey()).isEqualTo("item.brt.guns.minigun");
    }

    @Test
    void lootTableGivesTheBaseItemWithDataModelAndName() {
        JsonObject root = JsonParser.parseString(item.lootTable(LootTableFormat.CURRENT)).getAsJsonObject();
        assertThat(root.get("random_sequence").getAsString()).isEqualTo("brt:items/minigun");
        JsonObject entry = root.getAsJsonArray("pools").get(0).getAsJsonObject().getAsJsonArray("entries").get(0)
                .getAsJsonObject();
        assertThat(entry.get("name").getAsString()).isEqualTo("minecraft:poisonous_potato");
        var functions = entry.getAsJsonArray("modifier");
        assertThat(entry.has("functions")).isFalse();
        assertThat(functions.get(0).getAsJsonObject().get("type").getAsString()).isEqualTo("minecraft:set_custom_data");
        assertThat(functions.get(0).getAsJsonObject().get("tag").getAsString()).isEqualTo("{brt:{id:\"minigun\"}}");
        assertThat(functions.get(1).getAsJsonObject().getAsJsonObject("components").get("minecraft:item_model")
                .getAsString()).isEqualTo("brt:minigun");
        JsonObject setName = functions.get(2).getAsJsonObject();
        assertThat(setName.getAsJsonObject("name").get("translate").getAsString()).isEqualTo("item.brt.minigun");
        assertThat(setName.get("target").getAsString()).isEqualTo("item_name");
    }

    @Test
    void lootTableWritesOutTheBaseItemsDefaultComponents() {
        JsonObject defaults = JsonParser.parseString("""
                {"minecraft:max_damage": 1561, "minecraft:item_model": "minecraft:diamond_sword",
                 "minecraft:item_name": {"translate": "item.minecraft.diamond_sword"}, "minecraft:rarity": "common"}
                """).getAsJsonObject();
        ItemBoilerplate sword = ItemBoilerplate.of("brt:sword", "diamond_sword", "Sword", List.of())
                .withBaseComponents(defaults);
        defaults.addProperty("minecraft:max_stack_size", 1);

        JsonObject components = JsonParser.parseString(sword.lootTable(LootTableFormat.CURRENT)).getAsJsonObject()
                .getAsJsonArray("pools").get(0).getAsJsonObject().getAsJsonArray("entries").get(0).getAsJsonObject()
                .getAsJsonArray("modifier").get(1).getAsJsonObject().getAsJsonObject("components");
        // in the report's order, own model in place of the base item's, name left to set_name, later changes not seen
        assertThat(components.keySet()).containsExactly("minecraft:max_damage", "minecraft:item_model",
                "minecraft:rarity");
        assertThat(components.get("minecraft:item_model").getAsString()).isEqualTo("brt:sword");
        assertThat(components.get("minecraft:max_damage").getAsInt()).isEqualTo(1561);
    }

    @Test
    void lootTableUsesTheVersionsKeys() {
        JsonObject entry = JsonParser.parseString(item.lootTable(LootTableFormat.LEGACY)).getAsJsonObject()
                .getAsJsonArray("pools").get(0).getAsJsonObject().getAsJsonArray("entries").get(0).getAsJsonObject();
        assertThat(entry.has("modifier")).isFalse();
        var functions = entry.getAsJsonArray("functions");
        assertThat(functions).hasSize(3);
        functions.forEach(function -> assertThat(function.getAsJsonObject().has("type")).isFalse());
        assertThat(functions.get(2).getAsJsonObject().get("function").getAsString()).isEqualTo("minecraft:set_name");
    }

    @Test
    void modifiersComeLastAsIds() {
        String written = """
                "brt:item/lore",
                {"function": "minecraft:reference", "name": "brt:lore"}""";
        ItemBoilerplate.Modifiers parsed = ItemBoilerplate.parseModifiers(written);
        assertThat(parsed.problem()).isNull();
        assertThat(parsed.functions()).hasSize(2);
        assertThat(ItemBoilerplate.parseModifiers("[" + written + "]").functions()).isEqualTo(parsed.functions());
        assertThat(ItemBoilerplate.parseModifiers("  ").functions()).isEmpty();
        assertThat(ItemBoilerplate.parseModifiers("brt:item/lore").problem()).isNotNull();
        assertThat(ItemBoilerplate.parseModifiers("\"a\" \"b\"").problem()).isNotNull();
        assertThat(ItemBoilerplate.parseModifiers("1").problem()).isNotNull();
        assertThat(ItemBoilerplate.parseModifiers(ItemBoilerplate.modifiersText(parsed.functions())).functions())
                .isEqualTo(parsed.functions());

        var functions = JsonParser.parseString(ItemBoilerplate.of("brt:minigun", "stick", "M", parsed.functions())
                .lootTable(LootTableFormat.CURRENT)).getAsJsonObject().getAsJsonArray("pools").get(0).getAsJsonObject()
                .getAsJsonArray("entries").get(0).getAsJsonObject().getAsJsonArray("modifier");
        assertThat(functions).hasSize(5);
        assertThat(functions.get(3).getAsString()).isEqualTo("brt:item/lore");
        assertThat(functions.get(4).getAsJsonObject().get("name").getAsString()).isEqualTo("brt:lore");
    }

    @Test
    void assetsPointAtEachOther() {
        assertThat(JsonParser.parseString(item.itemDefinition()).getAsJsonObject().getAsJsonObject("model")
                .get("model").getAsString()).isEqualTo("brt:item/minigun");
        JsonObject model = JsonParser.parseString(item.model()).getAsJsonObject();
        assertThat(model.get("parent").getAsString()).isEqualTo("minecraft:item/generated");
        assertThat(model.getAsJsonObject("textures").get("layer0").getAsString()).isEqualTo("brt:item/minigun");
    }

    @Test
    void filesFollowTheLayout() {
        Path data = Path.of("pack", "data");
        Path assets = Path.of("res", "assets");
        ItemBoilerplate.Files singular = item.files(data, assets, DataPackLayout.legacy(true));
        assertThat(singular.lootTable()).isEqualTo(data.resolve("brt/loot_table/items/minigun.json"));
        assertThat(singular.itemDefinition()).isEqualTo(assets.resolve("brt/items/minigun.json"));
        assertThat(singular.model()).isEqualTo(assets.resolve("brt/models/item/minigun.json"));
        assertThat(singular.texture()).isEqualTo(assets.resolve("brt/textures/item/minigun.png"));
        assertThat(singular.lang()).isEqualTo(assets.resolve("brt/lang/en_us.json"));
        assertThat(item.files(data, assets, DataPackLayout.legacy(false)).lootTable())
                .isEqualTo(data.resolve("brt/loot_tables/items/minigun.json"));
        ItemBoilerplate.Files dataOnly = item.files(data, null, DataPackLayout.legacy(true));
        assertThat(dataOnly.created()).containsExactly(dataOnly.lootTable());
    }
}
