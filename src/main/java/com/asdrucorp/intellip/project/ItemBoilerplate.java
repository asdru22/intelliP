package com.asdrucorp.intellip.project;

import com.asdrucorp.intellip.language.DataPackLayout;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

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
 */
public record ItemBoilerplate(String namespace, String path, String baseItem, String name) {

    /** Where loot tables of items go below the namespace's loot table folder. */
    public static final String LOOT_TABLE_FOLDER = "items/";
    /** The blank texture's side, in pixels. */
    public static final int TEXTURE_SIZE = 16;

    private static final Pattern NAMESPACE = Pattern.compile("[a-z0-9_.\\-]+");
    private static final Pattern PATH = Pattern.compile("[a-z0-9_.\\-]+(/[a-z0-9_.\\-]+)*");
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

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
    public static ItemBoilerplate of(String id, String baseItem, String name) {
        int colon = id.indexOf(':');
        return new ItemBoilerplate(id.substring(0, colon), id.substring(colon + 1), normalize(baseItem), name);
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

    /** The loot table: one entry of the base item, with the item's custom data, item model and name. */
    public String lootTable() {
        JsonObject customData = new JsonObject();
        customData.addProperty("type", "minecraft:set_custom_data");
        customData.addProperty("tag", "{" + namespace + ":{id:" + GSON.toJson(path) + "}}");

        JsonObject components = new JsonObject();
        components.addProperty("minecraft:item_model", id());
        JsonObject setComponents = new JsonObject();
        setComponents.addProperty("type", "minecraft:set_components");
        setComponents.add("components", components);

        JsonObject translate = new JsonObject();
        translate.addProperty("translate", translationKey());
        JsonObject setName = new JsonObject();
        setName.addProperty("type", "minecraft:set_name");
        setName.add("name", translate);
        setName.addProperty("target", "item_name");

        JsonArray functions = new JsonArray();
        functions.add(customData);
        functions.add(setComponents);
        functions.add(setName);

        JsonObject entry = new JsonObject();
        entry.addProperty("type", "minecraft:item");
        entry.addProperty("name", baseItem);
        entry.add("functions", functions);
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
        return GSON.toJson(root) + "\n";
    }

    /** The item model definition ({@code assets/<ns>/items/<path>.json}): the model below. */
    public String itemDefinition() {
        JsonObject model = new JsonObject();
        model.addProperty("type", "minecraft:model");
        model.addProperty("model", modelId());
        JsonObject root = new JsonObject();
        root.add("model", model);
        return GSON.toJson(root) + "\n";
    }

    /** The model ({@code assets/<ns>/models/item/<path>.json}): a flat item of the texture. */
    public String model() {
        JsonObject textures = new JsonObject();
        textures.addProperty("layer0", modelId());
        JsonObject root = new JsonObject();
        root.addProperty("parent", "minecraft:item/generated");
        root.add("textures", textures);
        return GSON.toJson(root) + "\n";
    }

    /** {@code brt:item/minigun}: the model's id, and its texture's. */
    public String modelId() {
        return namespace + ":item/" + path;
    }
}
