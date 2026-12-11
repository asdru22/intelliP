package com.asdrucorp.intellip.language.json;

import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;
import com.google.gson.stream.JsonWriter;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * Reads and writes a {@link JsonSchema}, so it is learned once per Minecraft version and cached next to the version's
 * reports. Compact keys: {@code n} count, {@code t} types, {@code s} strings, {@code m} many strings, {@code f} fields,
 * {@code v} variants, {@code i} items, {@code a} any value of a map, {@code r} reference as
 * {@code [id, registry, tags, strict, extension, tagIds]}, {@code g} number range as
 * {@code [integer, min, minExclusive, max, maxExclusive]} (null bounds), {@code e} the names an enum allows. A shape reached from several places (shared by {@link ShapeInterner}) is written
 * once in {@code shared} and elsewhere as {@code {"@": index}}, so the copies learning makes are neither written nor
 * read back more than once. {@code models} holds each vanilla model's parent and texture variables as
 * {@code [parent or "", variable …]}.
 */
public final class JsonSchemaCodec {

    /** Bumped whenever learning changes, so caches of older builds are learned again. */
    public static final int FORMAT = 29;

    private JsonSchemaCodec() {
    }

    public static void write(JsonSchema schema, Writer out) throws IOException {
        Map<String, Shape> roots = new TreeMap<>(schema.roots());
        Map<String, Map<String, Shape>> tables = new TreeMap<>();
        schema.tables().forEach((registry, types) -> tables.put(registry, new TreeMap<>(types)));
        List<Shape> shared = shared(roots, tables);
        Map<Shape, Integer> ids = new IdentityHashMap<>();
        JsonWriter writer = new JsonWriter(out);
        writer.beginObject();
        writer.name("format").value(FORMAT);
        // before everything that refers to them; each one only refers to those before it
        writer.name("shared").beginArray();
        for (Shape shape : shared) {
            writeBody(shape, writer, ids);
            ids.put(shape, ids.size());
        }
        writer.endArray();
        writer.name("roots");
        writeMap(roots, writer, ids);
        writer.name("tables").beginObject();
        for (Map.Entry<String, Map<String, Shape>> table : tables.entrySet()) {
            writer.name(table.getKey());
            writeMap(table.getValue(), writer, ids);
        }
        writer.endObject();
        writer.name("models").beginObject();
        for (Map.Entry<String, TextureVariables.Model> model
                : new TreeMap<>(schema.textureVariables().models()).entrySet()) {
            writer.name(model.getKey()).beginArray();
            writer.value(model.getValue().parent() == null ? "" : model.getValue().parent());
            for (String variable : model.getValue().variables()) {
                writer.value(variable);
            }
            writer.endArray();
        }
        writer.endObject();
        writer.name("sprites").beginArray();
        for (String sprite : schema.textureVariables().sprites()) {
            writer.value(sprite);
        }
        writer.endArray();
        writer.endObject();
        writer.flush();
    }

    /** The shapes reached more than once, each after every shared shape below it. */
    private static List<Shape> shared(Map<String, Shape> roots, Map<String, Map<String, Shape>> tables) {
        Map<Shape, Integer> parents = new IdentityHashMap<>();
        Deque<Shape> pending = new ArrayDeque<>(roots.values());
        tables.values().forEach(types -> pending.addAll(types.values()));
        while (!pending.isEmpty()) {
            Shape shape = pending.pop();
            if (parents.merge(shape, 1, Integer::sum) == 1) {
                children(shape).forEach(pending::push);
            }
        }
        List<Shape> order = new ArrayList<>();
        Set<Shape> visited = Collections.newSetFromMap(new IdentityHashMap<>());
        for (Shape root : roots.values()) {
            postOrder(root, parents, visited, order);
        }
        for (Map<String, Shape> types : tables.values()) {
            for (Shape shape : types.values()) {
                postOrder(shape, parents, visited, order);
            }
        }
        return order;
    }

    private static void postOrder(Shape shape, Map<Shape, Integer> parents, Set<Shape> visited, List<Shape> order) {
        if (!visited.add(shape)) {
            return;
        }
        for (Shape child : children(shape)) {
            postOrder(child, parents, visited, order);
        }
        if (parents.get(shape) > 1) {
            order.add(shape);
        }
    }

    private static List<Shape> children(Shape shape) {
        List<Shape> children = new ArrayList<>();
        if (shape.fields != null) {
            children.addAll(shape.fields.values());
        }
        if (shape.variants != null) {
            children.addAll(shape.variants.values());
        }
        if (shape.items != null) {
            children.add(shape.items);
        }
        if (shape.any != null) {
            children.add(shape.any);
        }
        return children;
    }

    /** A shared shape as {@code {"@": index}}, any other in full. */
    private static void write(Shape shape, JsonWriter writer, Map<Shape, Integer> ids) throws IOException {
        Integer id = ids.get(shape);
        if (id != null) {
            writer.beginObject().name("@").value(id).endObject();
        } else {
            writeBody(shape, writer, ids);
        }
    }

    private static void writeBody(Shape shape, JsonWriter writer, Map<Shape, Integer> ids) throws IOException {
        writer.beginObject();
        writer.name("n").value(shape.count);
        writer.name("t").value(shape.types);
        if (shape.strings != null) {
            writer.name("s").beginArray();
            for (String string : shape.strings) {
                writer.value(string);
            }
            writer.endArray();
        }
        if (shape.manyStrings) {
            writer.name("m").value(true);
        }
        if (shape.fields != null) {
            writer.name("f");
            writeMap(shape.fields, writer, ids);
        }
        if (shape.variants != null) {
            writer.name("v");
            writeMap(shape.variants, writer, ids);
        }
        if (shape.items != null) {
            writer.name("i");
            write(shape.items, writer, ids);
        }
        if (shape.any != null) {
            writer.name("a");
            write(shape.any, writer, ids);
        }
        if (shape.dispatchRegistry != null) {
            writer.name("d").beginArray().value(shape.dispatchKey).value(shape.dispatchRegistry).endArray();
        }
        if (shape.reference != null) {
            Reference reference = shape.reference;
            writer.name("r").beginArray().value(reference.id()).value(reference.registry()).value(reference.tags())
                    .value(reference.strict()).value(reference.extension()).value(reference.tagIds()).endArray();
        }
        if (shape.range != null) {
            NumberRange range = shape.range;
            writer.name("g").beginArray().value(range.integer());
            if (range.min() == null) {
                writer.nullValue();
            } else {
                writer.value(range.min());
            }
            writer.value(range.minExclusive());
            if (range.max() == null) {
                writer.nullValue();
            } else {
                writer.value(range.max());
            }
            writer.value(range.maxExclusive()).endArray();
        }
        if (shape.allowed != null) {
            writer.name("e").beginArray();
            for (String name : shape.allowed) {
                writer.value(name);
            }
            writer.endArray();
        }
        writer.endObject();
    }

    private static Double nullableDouble(JsonReader reader) throws IOException {
        if (reader.peek() == JsonToken.NULL) {
            reader.nextNull();
            return null;
        }
        return reader.nextDouble();
    }

    private static void writeMap(Map<String, Shape> shapes, JsonWriter writer, Map<Shape, Integer> ids)
            throws IOException {
        writer.beginObject();
        for (Map.Entry<String, Shape> entry : shapes.entrySet()) {
            writer.name(entry.getKey());
            write(entry.getValue(), writer, ids);
        }
        writer.endObject();
    }

    /** The schema in {@code in}, or empty if it was written by a build with another {@link #FORMAT}. */
    public static Optional<JsonSchema> read(Reader in) throws IOException {
        JsonReader reader = new JsonReader(in);
        int format = -1;
        Map<String, Shape> roots = new HashMap<>();
        Map<String, Map<String, Shape>> tables = new HashMap<>();
        List<Shape> shared = new ArrayList<>();
        Map<String, TextureVariables.Model> models = new HashMap<>();
        Set<String> sprites = new TreeSet<>();
        reader.beginObject();
        while (reader.hasNext()) {
            String name = reader.nextName();
            switch (name) {
                case "format" -> {
                    format = reader.nextInt();
                    if (format != FORMAT) {
                        return Optional.empty();
                    }
                }
                case "shared" -> {
                    reader.beginArray();
                    while (reader.hasNext()) {
                        shared.add(readShape(reader, shared));
                    }
                    reader.endArray();
                }
                case "roots" -> roots = readMap(reader, shared);
                case "tables" -> {
                    reader.beginObject();
                    while (reader.hasNext()) {
                        tables.put(reader.nextName(), readMap(reader, shared));
                    }
                    reader.endObject();
                }
                case "models" -> {
                    reader.beginObject();
                    while (reader.hasNext()) {
                        String id = reader.nextName();
                        reader.beginArray();
                        String parent = reader.nextString();
                        List<String> variables = new ArrayList<>();
                        while (reader.hasNext()) {
                            variables.add(reader.nextString());
                        }
                        reader.endArray();
                        models.put(id, new TextureVariables.Model(parent.isEmpty() ? null : parent, variables));
                    }
                    reader.endObject();
                }
                case "sprites" -> {
                    reader.beginArray();
                    while (reader.hasNext()) {
                        sprites.add(reader.nextString());
                    }
                    reader.endArray();
                }
                default -> reader.skipValue();
            }
        }
        reader.endObject();
        TextureVariables textureVariables = models.isEmpty() && sprites.isEmpty() ? TextureVariables.EMPTY
                : new TextureVariables(models, sprites);
        return format == FORMAT ? Optional.of(new JsonSchema(roots, tables, textureVariables)) : Optional.empty();
    }

    private static Map<String, Shape> readMap(JsonReader reader, List<Shape> shared) throws IOException {
        Map<String, Shape> shapes = new TreeMap<>();
        reader.beginObject();
        while (reader.hasNext()) {
            shapes.put(reader.nextName(), readShape(reader, shared));
        }
        reader.endObject();
        return shapes;
    }

    /** A shape written in full, or the shared shape {@code {"@": index}} names. */
    private static Shape readShape(JsonReader reader, List<Shape> shared) throws IOException {
        Shape shape = new Shape();
        reader.beginObject();
        while (reader.hasNext()) {
            switch (reader.nextName()) {
                case "@" -> {
                    int id = reader.nextInt();
                    if (id < 0 || id >= shared.size()) {
                        throw new IOException("Unknown shared shape " + id);
                    }
                    shape = shared.get(id);
                }
                case "n" -> shape.count = reader.nextInt();
                case "t" -> shape.types = reader.nextInt();
                case "s" -> {
                    shape.strings = new LinkedHashSet<>();
                    reader.beginArray();
                    while (reader.hasNext()) {
                        shape.strings.add(reader.nextString());
                    }
                    reader.endArray();
                }
                case "m" -> shape.manyStrings = reader.nextBoolean();
                case "f" -> shape.fields = readMap(reader, shared);
                case "v" -> shape.variants = readMap(reader, shared);
                case "i" -> shape.items = readShape(reader, shared);
                case "a" -> shape.any = readShape(reader, shared);
                case "d" -> {
                    reader.beginArray();
                    shape.dispatchKey = reader.nextString();
                    shape.dispatchRegistry = reader.nextString();
                    reader.endArray();
                }
                case "r" -> {
                    reader.beginArray();
                    String id = reader.nextString();
                    boolean registry = reader.nextBoolean();
                    boolean tags = reader.nextBoolean();
                    boolean strict = reader.nextBoolean();
                    boolean extension = reader.peek() == JsonToken.BOOLEAN && reader.nextBoolean();
                    boolean tagIds = reader.peek() == JsonToken.BOOLEAN && reader.nextBoolean();
                    while (reader.peek() != JsonToken.END_ARRAY) {
                        reader.skipValue();
                    }
                    reader.endArray();
                    shape.reference = new Reference(id, registry, tags, strict, extension, tagIds);
                }
                case "g" -> {
                    reader.beginArray();
                    boolean integer = reader.nextBoolean();
                    Double min = nullableDouble(reader);
                    boolean minExclusive = reader.nextBoolean();
                    Double max = nullableDouble(reader);
                    boolean maxExclusive = reader.nextBoolean();
                    reader.endArray();
                    shape.range = new NumberRange(integer, min, minExclusive, max, maxExclusive);
                }
                case "e" -> {
                    List<String> names = new ArrayList<>();
                    reader.beginArray();
                    while (reader.hasNext()) {
                        names.add(reader.nextString());
                    }
                    reader.endArray();
                    shape.allowed = List.copyOf(names);
                }
                default -> reader.skipValue();
            }
        }
        reader.endObject();
        return shape;
    }
}
