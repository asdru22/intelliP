package com.asdrucorp.intellip.language.json;

import com.asdrucorp.intellip.language.RegistryData;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

/**
 * The texture variables of block and item models ({@code "#all"}, {@code "#layer0"}): what a model's faces and
 * {@code textures} may refer to with {@code #name}. A variable is any key of a {@code textures} object and any
 * {@code #name} written in a model, in the model itself or in the models it inherits from through {@code parent}: a
 * template like {@code block/cube} uses {@code #down} in its faces and leaves defining it to its children.
 *
 * <p>Learned from the client jar's models ({@link JsonSchemaBuilder#addAsset}), cached with the schema. Immutable.
 */
public final class TextureVariables {

    public static final TextureVariables EMPTY = new TextureVariables(Map.of());

    /** How far a parent chain is followed: vanilla's deepest is a handful of models; a cycle stops here. */
    private static final int MAX_DEPTH = 32;

    /**
     * One model: its parent's id (with namespace, {@code minecraft:block/cube}) or null, and the variables it names
     * itself, in the order written.
     */
    public record Model(String parent, List<String> variables) {

        public Model {
            variables = List.copyOf(variables);
        }
    }

    private final Map<String, Model> models;
    private final Set<String> sprites;
    private volatile Set<String> names;

    public TextureVariables(Map<String, Model> models) {
        this(models, Set.of());
    }

    /** @param sprites the sprites atlases make that are no file ({@link #sprites()}) */
    public TextureVariables(Map<String, Model> models, Set<String> sprites) {
        this.models = Map.copyOf(models);
        this.sprites = java.util.Collections.unmodifiableSet(new java.util.TreeSet<>(sprites));
    }

    /**
     * The textures atlases make that are no file of the client jar, sorted: each texture of a {@code
     * paletted_permutations} source recolored by each permutation ({@code minecraft:trims/items/boots_trim} with {@code
     * amethyst} is {@code minecraft:trims/items/boots_trim_amethyst}). Models name them like files.
     */
    public Set<String> sprites() {
        return sprites;
    }

    /**
     * Every variable some model names, sorted: what a model may leave to the models built on it ({@code "up": "#top"}
     * in a parent, whose children set {@code top}).
     */
    public Set<String> names() {
        Set<String> all = names;
        if (all == null) {
            all = new java.util.TreeSet<>();
            for (Model model : models.values()) {
                all.addAll(model.variables());
            }
            names = all = java.util.Collections.unmodifiableSet(all);
        }
        return all;
    }

    /** Every model, by id with namespace ({@code minecraft:block/cube_all}). */
    public Map<String, Model> models() {
        return models;
    }

    /**
     * The variables of model {@code id} and every model it inherits from, nearest first; empty when the model is not
     * known. {@code id} may lack its namespace ({@code block/cube_all} is {@code minecraft:block/cube_all}).
     */
    public Set<String> inherited(String id) {
        Set<String> variables = new LinkedHashSet<>();
        Set<String> seen = new LinkedHashSet<>();
        String current = id == null ? null : modelId(id);
        for (int i = 0; i < MAX_DEPTH && current != null && seen.add(current); i++) {
            Model model = models.get(current);
            if (model == null) {
                break;
            }
            variables.addAll(model.variables());
            current = model.parent();
        }
        return variables;
    }

    /** A model's id as {@code parent} writes it, with namespace: {@code block/cube} is {@code minecraft:block/cube}. */
    public static String modelId(String written) {
        String id = written.trim();
        return id.indexOf(':') < 0 ? "minecraft:" + id : id;
    }

    /**
     * The id of a model file given relative to {@code assets/} ({@code minecraft/models/block/stone.json} is
     * {@code minecraft:block/stone}), or null when it is not a model.
     */
    public static String idOfAssetPath(String assetPath) {
        String path = assetPath.replace('\\', '/');
        int slash = path.indexOf('/');
        if (slash < 0 || !path.startsWith("models/", slash + 1) || !path.endsWith(".json")) {
            return null;
        }
        return path.substring(0, slash) + ":" + path.substring(slash + 1 + "models/".length(), path.length() - 5);
    }

    /** One model file, as the game's model loader reads it (Gson). */
    public static Model of(JsonElement json) {
        if (!(json instanceof JsonObject object)) {
            return new Model(null, List.of());
        }
        Set<String> variables = new LinkedHashSet<>();
        if (object.get("textures") instanceof JsonObject textures) {
            textures.entrySet().forEach(entry -> {
                variables.add(entry.getKey());
                if (entry.getValue().isJsonPrimitive()) {
                    reference(entry.getValue().getAsString(), variables::add);
                }
            });
        }
        if (object.get("elements") instanceof JsonArray elements) {
            for (JsonElement element : elements) {
                if (element instanceof JsonObject e && e.get("faces") instanceof JsonObject faces) {
                    for (Map.Entry<String, JsonElement> face : faces.entrySet()) {
                        if (face.getValue() instanceof JsonObject f && f.get("texture") != null
                                && f.get("texture").isJsonPrimitive()) {
                            reference(f.get("texture").getAsString(), variables::add);
                        }
                    }
                }
            }
        }
        String parent = object.get("parent") != null && object.get("parent").isJsonPrimitive()
                ? modelId(object.get("parent").getAsString()) : null;
        return new Model(parent, List.copyOf(variables));
    }

    /**
     * The variables an open model file names itself, leaving out the string {@code skip} (the one being written), and
     * its {@code parent} as written, or null.
     */
    public static Model of(JsonNode root, JsonNode skip) {
        if (!(root instanceof JsonNode.ObjectNode object)) {
            return new Model(null, List.of());
        }
        Set<String> variables = new LinkedHashSet<>();
        if (object.get("textures") instanceof JsonNode.ObjectNode textures) {
            for (JsonNode.Member member : textures.members()) {
                if (!member.key().value().isEmpty()) {
                    variables.add(member.key().value());
                }
                if (member.value() instanceof JsonNode.StringNode value && value != skip) {
                    reference(value.value(), variables::add);
                }
            }
        }
        if (object.get("elements") instanceof JsonNode.ArrayNode elements) {
            for (JsonNode element : elements.items()) {
                if (element instanceof JsonNode.ObjectNode e && e.get("faces") instanceof JsonNode.ObjectNode faces) {
                    for (JsonNode.Member face : faces.members()) {
                        if (face.value() instanceof JsonNode.ObjectNode f
                                && f.get("texture") instanceof JsonNode.StringNode texture && texture != skip) {
                            reference(texture.value(), variables::add);
                        }
                    }
                }
            }
        }
        String parent = object.get("parent") instanceof JsonNode.StringNode p && !p.value().isBlank()
                ? p.value() : null;
        return new Model(parent, List.copyOf(variables));
    }

    private static void reference(String value, Consumer<String> to) {
        if (value.length() > 1 && value.charAt(0) == '#') {
            to.accept(value.substring(1));
        }
    }

    /** A builder's collection of models, for {@link JsonSchemaBuilder}. */
    static final class Collector {

        private final Map<String, Model> models = new HashMap<>();
        private final Set<String> sprites = new java.util.TreeSet<>();

        void add(String assetPath, JsonElement json) {
            String id = idOfAssetPath(assetPath);
            if (id != null) {
                models.put(id, of(json));
            }
            String path = assetPath.replace('\\', '/');
            int slash = path.indexOf('/');
            if (slash > 0 && path.startsWith("atlases/", slash + 1) && json != null && json.isJsonObject()) {
                atlas(json.getAsJsonObject());
            }
        }

        /** The {@code paletted_permutations} sources of an atlas: texture × permutation, joined by the separator. */
        private void atlas(com.google.gson.JsonObject atlas) {
            if (!(atlas.get("sources") instanceof com.google.gson.JsonArray sources)) {
                return;
            }
            for (JsonElement element : sources) {
                if (!(element instanceof com.google.gson.JsonObject source)
                        || !(source.get("type") instanceof com.google.gson.JsonPrimitive type)
                        || !RegistryData.normalize(type.getAsString()).equals("minecraft:paletted_permutations")
                        || !(source.get("textures") instanceof com.google.gson.JsonArray textures)
                        || !(source.get("permutations") instanceof com.google.gson.JsonObject permutations)) {
                    continue;
                }
                String separator = source.get("separator") instanceof com.google.gson.JsonPrimitive written
                        ? written.getAsString() : "_";
                for (JsonElement texture : textures) {
                    if (texture instanceof com.google.gson.JsonPrimitive name && name.isString()) {
                        for (String permutation : permutations.keySet()) {
                            sprites.add(RegistryData.normalize(name.getAsString()) + separator + permutation);
                        }
                    }
                }
            }
        }

        TextureVariables build() {
            return models.isEmpty() && sprites.isEmpty() ? EMPTY : new TextureVariables(models, sprites);
        }
    }
}
