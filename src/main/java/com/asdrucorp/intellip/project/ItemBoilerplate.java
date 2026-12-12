package com.asdrucorp.intellip.project;

import com.asdrucorp.intellip.language.DataPackLayout;
import com.asdrucorp.intellip.language.GameData;
import com.asdrucorp.intellip.language.LootTableFormat;
import com.asdrucorp.intellip.store.Json;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import com.google.gson.Strictness;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;
import com.google.gson.JsonObject;

import java.io.IOException;
import java.io.StringReader;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * The files a new custom item starts from: a loot table that gives it (the base item with its custom data, item model
 * and name), its item model definition ({@code assets/<ns>/items/}), a model with a blank texture, and its
 * {@code en_us} name. Plain values: the caller writes them.
 *
 * @param namespace the item's namespace, e.g. {@code brt}
 * @param path      the item's path, e.g. {@code minigun} or {@code weapons/minigun}
 * @param baseItem  the vanilla item it is made of, e.g. {@code minecraft:poisonous_potato}
 * @param name      its default ({@code en_us}) name, e.g. "Minigun"
 * @param modifiers loot functions the entry applies last, as written: an item modifier's id
 *                  ({@code "brt:item/add_tooltip_lore"}, 26.x) or any function object
 *                  ({@code {"function": "minecraft:reference", "name": "brt:add_tooltip_lore"}}, before 26.x)
 * @param baseComponents the base item's default components ({@code minecraft:max_damage} …), written out in the loot
 *                  table so they can be changed there; empty when the version's report is not known
 */
public record ItemBoilerplate(String namespace, String path, String baseItem, String name,
                              List<JsonElement> modifiers, JsonObject baseComponents) {

    /** Set by the loot table's own functions, never copied from the base item. */
    private static final String ITEM_MODEL = "minecraft:item_model";
    private static final String ITEM_NAME = "minecraft:item_name";

    public ItemBoilerplate {
        modifiers = List.copyOf(modifiers);
        baseComponents = baseComponents == null ? new JsonObject() : baseComponents.deepCopy();
    }

    /** Where loot tables of items go below the namespace's loot table folder. */
    public static final String LOOT_TABLE_FOLDER = "items/";
    /** The blank texture's side, in pixels. */
    public static final int TEXTURE_SIZE = 16;

    private static final Pattern NAMESPACE = Pattern.compile("[a-z0-9_.\\-]+");
    private static final Pattern PATH = Pattern.compile("[a-z0-9_.\\-]+(/[a-z0-9_.\\-]+)*");

    /**
     * The files of one item in a project: data pack files below {@code data}, resource pack files below {@code assets}
     * (null when the project has no resource pack).
     */
    public record Files(Path lootTable, Path itemDefinition, Path model, Path texture, Path lang) {

        /** Every file that is created (the language file may exist already: it gets a key). */
        public List<Path> created() {
            List<Path> files = new ArrayList<>();
            files.add(lootTable);
            if (itemDefinition != null) {
                files.add(itemDefinition);
                files.add(model);
                files.add(texture);
            }
            return files;
        }
    }

    /** What is wrong with an id written as {@code namespace:path}, or empty if it is a fine item id. */
    public static Optional<String> idProblem(String id) {
        if (id == null || id.isBlank()) {
            return Optional.of("Enter the item's id, e.g. my_pack:ruby_sword");
        }
        int colon = id.indexOf(':');
        if (colon < 0) {
            return Optional.of("Write the id with its namespace: namespace:" + id);
        }
        String namespace = id.substring(0, colon);
        String path = id.substring(colon + 1);
        if (namespace.equals("minecraft")) {
            return Optional.of("Use your own namespace, not minecraft");
        }
        if (!NAMESPACE.matcher(namespace).matches()) {
            return Optional.of("The namespace may only hold a-z, 0-9, _, - and .");
        }
        if (!PATH.matcher(path).matches()) {
            return Optional.of(path.isEmpty() ? "Enter a name after the namespace"
                    : "The name may only hold a-z, 0-9, _, -, . and / between folders");
        }
        return Optional.empty();
    }

    /** The item with id {@code namespace:path} ({@link #idProblem} must have found nothing). */
    public static ItemBoilerplate of(String id, String baseItem, String name, List<JsonElement> modifiers) {
        int colon = id.indexOf(':');
        return new ItemBoilerplate(id.substring(0, colon), id.substring(colon + 1), normalize(baseItem), name,
                modifiers, new JsonObject());
    }

    /** This item with the base item's default components ({@link GameData#defaultComponents}) written out. */
    public ItemBoilerplate withBaseComponents(JsonObject components) {
        return new ItemBoilerplate(namespace, path, baseItem, name, modifiers, components);
    }

    /** What a modifiers field holds: the loot functions it lists, or why it is not JSON (then null). */
    public record Modifiers(List<JsonElement> functions, String problem) {
    }

    /**
     * The loot functions written in one field: JSON values separated by commas, as they go into the entry's list
     * ({@code "brt:item/lore", {"function": "minecraft:reference", "name": "brt:lore"}}); blank = none. An enclosing
     * {@code [ ]} is optional. Each value is an id in quotes or an object.
     */
    public static Modifiers parseModifiers(String text) {
        String trimmed = text.strip();
        if (trimmed.isEmpty()) {
            return new Modifiers(List.of(), null);
        }
        if (!trimmed.startsWith("[")) {
            trimmed = "[" + trimmed + "]";
        }
        try {
            JsonReader reader = new JsonReader(new StringReader(trimmed));
            reader.setStrictness(Strictness.STRICT);
            JsonElement parsed = JsonParser.parseReader(reader);
            if (reader.peek() != JsonToken.END_DOCUMENT) {
                return new Modifiers(null, "Item modifiers: unexpected text after the last value");
            }
            List<JsonElement> functions = new ArrayList<>();
            for (JsonElement function : parsed.getAsJsonArray()) {
                if (!function.isJsonObject()
                        && !(function.isJsonPrimitive() && function.getAsJsonPrimitive().isString())) {
                    return new Modifiers(null, "Item modifiers: each one is an id in quotes or a { } object");
                }
                functions.add(function);
            }
            return new Modifiers(functions, null);
        } catch (IOException | RuntimeException e) {
            return new Modifiers(null, "Item modifiers are not JSON: write \"ns:id\" in quotes or { } objects");
        }
    }

    /** The loot functions as the modifiers field shows them: one value after another (objects spread out), commas between. */
    public static String modifiersText(List<JsonElement> functions) {
        List<String> parts = new ArrayList<>();
        for (JsonElement function : functions) {
            parts.add(Json.PRETTY.toJson(function));
        }
        return String.join(",\n", parts);
    }

    /** {@code stick} → {@code minecraft:stick}; ids with a namespace stay as they are. */
    public static String normalize(String id) {
        String trimmed = id.trim();
        return trimmed.contains(":") ? trimmed : "minecraft:" + trimmed;
    }

    /** {@code brt:minigun}. */
    public String id() {
        return namespace + ":" + path;
    }

    /** The name's translation key, {@code item.brt.minigun} (folders become dots, like the game's own keys). */
    public String translationKey() {
        return translationKey(namespace, path);
    }

    /** The translation key of an item id, as {@link #translationKey()}. */
    public static String translationKey(String namespace, String path) {
        return "item." + namespace + "." + path.replace('/', '.');
    }

    /** The loot table that gives the item, {@code brt:items/minigun}; also its random sequence. */
    public String lootTableId() {
        return namespace + ":" + LOOT_TABLE_FOLDER + path;
    }

    /** Where the files go: {@code data} is a data pack's {@code data/}, {@code assets} a resource pack's (or null). */
    public Files files(Path data, Path assets, DataPackLayout layout) {
        String lootTable = layout.path(lootTableId(), "minecraft:loot_table").orElseThrow();
        Path itemDefinition = null;
        Path model = null;
        Path texture = null;
        Path lang = null;
        if (assets != null) {
            Path ns = assets.resolve(namespace);
            itemDefinition = ns.resolve("items").resolve(path + ".json");
            model = ns.resolve("models").resolve("item").resolve(path + ".json");
            texture = ns.resolve("textures").resolve("item").resolve(path + ".png");
            lang = ns.resolve("lang").resolve("en_us.json");
        }
        return new Files(data.resolve(lootTable), itemDefinition, model, texture, lang);
    }

    /**
     * The loot table: one entry of the base item, with the item's custom data, the base item's default components (its
     * own model and name left out), the item's model and name, written with the keys of {@code format} (the version's: {@code modifier} / {@code type} in 26.x, {@code functions} /
     * {@code function} before).
     */
    public String lootTable(LootTableFormat format) {
        String type = format.typeKey();
        JsonObject customData = new JsonObject();
        customData.addProperty(type, "minecraft:set_custom_data");
        customData.addProperty("tag", "{" + namespace + ":{id:" + Json.PRETTY.toJson(path) + "}}");

        JsonObject components = new JsonObject();
        // the defaults in the report's order, the item's own model where the base item's was
        baseComponents.entrySet().forEach(component -> {
            if (component.getKey().equals(ITEM_MODEL)) {
                components.addProperty(ITEM_MODEL, id());
            } else if (!component.getKey().equals(ITEM_NAME)) {
                components.add(component.getKey(), component.getValue().deepCopy());
            }
        });
        if (!components.has(ITEM_MODEL)) {
            components.addProperty(ITEM_MODEL, id());
        }
        JsonObject setComponents = new JsonObject();
        setComponents.addProperty(type, "minecraft:set_components");
        setComponents.add("components", components);

        JsonObject translate = new JsonObject();
        translate.addProperty("translate", translationKey());
        JsonObject setName = new JsonObject();
        setName.addProperty(type, "minecraft:set_name");
        setName.add("name", translate);
        setName.addProperty("target", "item_name");

        JsonArray functions = new JsonArray();
        functions.add(customData);
        functions.add(setComponents);
        functions.add(setName);
        // An entry's functions are holders: an item modifier's id stands for the file (LootItemFunctions.CODEC).
        modifiers.forEach(function -> functions.add(function.deepCopy()));

        JsonObject entry = new JsonObject();
        entry.addProperty("type", "minecraft:item");
        entry.addProperty("name", baseItem);
        entry.add(format.modifiersKey(), functions);
        JsonArray entries = new JsonArray();
        entries.add(entry);

        JsonObject pool = new JsonObject();
        pool.addProperty("rolls", 1);
        pool.add("entries", entries);
        JsonArray pools = new JsonArray();
        pools.add(pool);

        JsonObject root = new JsonObject();
        root.add("pools", pools);
        root.addProperty("random_sequence", lootTableId());
        return Json.PRETTY.toJson(root) + "\n";
    }

    /** The item model definition ({@code assets/<ns>/items/<path>.json}): the model below. */
    public String itemDefinition() {
        JsonObject model = new JsonObject();
        model.addProperty("type", "minecraft:model");
        model.addProperty("model", modelId());
        JsonObject root = new JsonObject();
        root.add("model", model);
        return Json.PRETTY.toJson(root) + "\n";
    }

    /** The model ({@code assets/<ns>/models/item/<path>.json}): a flat item of the texture. */
    public String model() {
        JsonObject textures = new JsonObject();
        textures.addProperty("layer0", modelId());
        JsonObject root = new JsonObject();
        root.addProperty("parent", "minecraft:item/generated");
        root.add("textures", textures);
        return Json.PRETTY.toJson(root) + "\n";
    }

    /** {@code brt:item/minigun}: the model's id, and its texture's. */
    public String modelId() {
        return namespace + ":item/" + path;
    }
}
