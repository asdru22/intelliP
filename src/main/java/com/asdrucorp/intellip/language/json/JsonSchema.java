package com.asdrucorp.intellip.language.json;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The shape of every kind of JSON file of one Minecraft version, learned from the vanilla data pack inside its server
 * jar ({@link JsonSchemaBuilder}). The game ships no JSON schema, but it ships thousands of files of each kind
 * (advancements, recipes, loot tables, worldgen …); what they contain is what the game accepts. Immutable once built.
 *
 * <p>Keyed by data pack kind id ({@code minecraft:advancement}, {@code minecraft:worldgen/biome}). Tags are not
 * learned: every tag file has the same, documented format (see {@code JsonLanguageSupport}).
 */
public final class JsonSchema {

    public static final JsonSchema EMPTY = new JsonSchema(Map.of());

    private final Map<String, Shape> roots;
    /** The variants of dispatching codecs, by type registry then type id, from the game's registrations. */
    private final Map<String, Map<String, Shape>> tables;
    /** Every variant anywhere, by variant key: where a position is unknown, an object's type still tells its keys. */
    private final Map<String, List<Shape>> variants = new HashMap<>();
    /** The texture variables of the client jar's models. */
    private final TextureVariables textureVariables;
    private final int size;

    JsonSchema(Map<String, Shape> roots) {
        this(roots, Map.of());
    }

    JsonSchema(Map<String, Shape> roots, Map<String, Map<String, Shape>> tables) {
        this(roots, tables, TextureVariables.EMPTY);
    }

    JsonSchema(Map<String, Shape> roots, Map<String, Map<String, Shape>> tables, TextureVariables textureVariables) {
        this.textureVariables = textureVariables;
        this.roots = Map.copyOf(roots);
        Map<String, Map<String, Shape>> copy = new HashMap<>();
        tables.forEach((registry, types) -> copy.put(registry, Map.copyOf(types)));
        this.tables = Map.copyOf(copy);
        int nodes = 0;
        // shapes are shared (ShapeInterner): each one is counted and listed once
        Set<Shape> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        Deque<Shape> pending = new ArrayDeque<>(this.roots.values());
        this.tables.values().forEach(types -> pending.addAll(types.values()));
        while (!pending.isEmpty()) {
            Shape shape = pending.pop();
            if (!seen.add(shape)) {
                continue;
            }
            nodes++;
            pending.addAll(shape.fields().values());
            shape.variants().forEach((key, variant) -> {
                variants.computeIfAbsent(key, k -> new ArrayList<>()).add(variant);
                pending.push(variant);
            });
            if (shape.items() != null) {
                pending.push(shape.items());
            }
            if (shape.any() != null) {
                pending.push(shape.any());
            }
        }
        // a shared variant is reached from each parent that holds it
        variants.replaceAll((key, shapes) -> {
            Set<Shape> distinct = Collections.newSetFromMap(new IdentityHashMap<>());
            return new ArrayList<>(shapes.stream().filter(distinct::add).toList());
        });
        this.size = nodes;
    }

    /** The root holding every item component, for the {@code [name=value]} section of items in commands. */
    public static final String ITEM_COMPONENTS = "item_components";

    /**
     * The key of the shape of values a command argument parser reads inline ({@code argument:minecraft:loot_modifier}),
     * from the codec the game hands its {@code ResourceOrIdArgument}; may take forms the kind's files do not (a list).
     */
    public static String argumentKind(String parser) {
        return "argument:" + parser;
    }

    /** The shape of whole files of a kind, or null when vanilla has none. */
    public Shape root(String kind) {
        return roots.get(kind);
    }

    public Map<String, Shape> roots() {
        return roots;
    }

    /**
     * The shape of objects of type {@code typeId} of the dispatching codec over {@code registry}
     * ({@code minecraft:context_float_provider_type}, {@code minecraft:add}), or null.
     */
    public Shape variant(String registry, String typeId) {
        Map<String, Shape> types = tables.get(registry);
        return types == null ? null : types.get(typeId);
    }

    /** Every variant table, by type registry. */
    public Map<String, Map<String, Shape>> tables() {
        return tables;
    }

    /** Every shape of objects whose type is {@code variantKey} ({@code type=minecraft:set_count}), in any kind of file. */
    public List<Shape> variants(String variantKey) {
        return variants.getOrDefault(variantKey, List.of());
    }

    /** The texture variables ({@code #all}) of the vanilla models, for completing them in a model. */
    public TextureVariables textureVariables() {
        return textureVariables;
    }

    public boolean isEmpty() {
        return roots.isEmpty();
    }

    /** Number of shapes, for logging. */
    public int size() {
        return size;
    }
}
