package com.asdrucorp.intellip.language.json;

import com.asdrucorp.intellip.language.DataPackLayout;
import com.asdrucorp.intellip.language.RegistryData;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * Lays the game's codecs ({@link CodecType}) over the shapes learned from vanilla files, so a position knows what the
 * game accepts there and not only what vanilla happens to write: fields vanilla never sets
 * ({@code rewards.function} of an advancement, rare loot function options) and the kind of string positions vanilla
 * never filled with a recognizable id.
 *
 * <p>Codecs carry no paths, so each learned object is paired with a record codec: from its parent (the record of
 * {@code rewards} is what the advancement record's {@code rewards} field reads), from the kind's root codec, or by its
 * keys (the record whose fields include every key vanilla wrote there, fitting tightest, and only when one fits best).
 * What the learned shape already says always wins: codecs only add.
 */
final class CodecAligner {

    /** Depth of a subtree added for a field vanilla never wrote. */
    private static final int NEW_DEPTH = 3;
    private static final int MAX_DEPTH = 64;

    private final List<CodecType.Record> records;
    private final Map<String, CodecType> roots;
    /** The codec of each type of a dispatching codec, by type registry then type id. */
    private final Map<String, Map<String, CodecType>> variants;
    private final RegistryData registries;
    /** Data pack kinds by the name a field would have: {@code function}, {@code loot_table}, {@code recipe} … */
    private final Map<String, String> kindsByName = new HashMap<>();
    private final Set<Shape> visited = Collections.newSetFromMap(new IdentityHashMap<>());
    /** What a text component is ({@link CodecType#TEXT} spelled out), or null when the game's codec was not read. */
    private final CodecType text;

    CodecAligner(List<CodecType.Record> records, Map<String, CodecType> roots,
                 Map<String, Map<String, CodecType>> variants, RegistryData registries, DataPackLayout layout) {
        this(records, roots, variants, registries, layout, null);
    }

    /**
     * @param text what a text component is, dispatching over variant tables that {@code variants} holds; null when
     *             unknown
     */
    CodecAligner(List<CodecType.Record> records, Map<String, CodecType> roots,
                 Map<String, Map<String, CodecType>> variants, RegistryData registries, DataPackLayout layout,
                 CodecType text) {
        this.text = text;
        this.records = records.stream().filter(r -> !r.fields().isEmpty()).toList();
        this.roots = roots;
        this.variants = variants;
        this.registries = registries;
        for (DataPackLayout.Kind kind : layout.kinds()) {
            String path = kind.id().substring(kind.id().indexOf(':') + 1);
            kindsByName.putIfAbsent(path.substring(path.lastIndexOf('/') + 1), kind.id());
        }
    }

    void align(Map<String, Shape> shapes) {
        for (Map.Entry<String, Shape> root : shapes.entrySet()) {
            apply(root.getValue(), roots.get(root.getKey()), 0);
        }
    }

    /**
     * The variant tables: for every type of every dispatching codec the game registers, the shape of its objects, built
     * from its codec. Nested dispatching positions are only marked ({@link Shape#dispatchRegistry}), so tables stay small
     * and recursive codecs (density functions, providers) resolve through the table at any depth.
     */
    Map<String, Map<String, Shape>> tables() {
        Map<String, Map<String, Shape>> tables = new HashMap<>();
        variants.forEach((registry, types) -> types.forEach((id, codec) -> {
            Shape shape = shapeOf(codec, "", NEW_DEPTH);
            if (shape != null && shape.has(Shape.OBJECT)) {
                tables.computeIfAbsent(registry, r -> new HashMap<>()).put(id, shape);
            }
        }));
        return tables;
    }

    /** Roots for kinds vanilla ships no file of, built from their codec alone. */
    void addMissingRoots(Map<String, Shape> shapes) {
        roots.forEach((kind, codec) -> {
            if (!shapes.containsKey(kind)) {
                Shape shape = shapeOf(codec, "", NEW_DEPTH);
                if (shape != null && shape.has(Shape.OBJECT)) {
                    shapes.put(kind, shape);
                }
            }
        });
    }

    /** Fills in what {@code codec} reads at a learned shape: missing fields, references, ranges and names. */
    void apply(Shape shape, CodecType codec) {
        apply(shape, codec, 0);
    }

    private void apply(Shape shape, CodecType codec, int depth) {
        if (depth > MAX_DEPTH) {
            return;
        }
        if (codec == null && !visited.add(shape)) {
            return;
        }
        codec = expand(codec);
        if (shape.types == 0 && codec != null) {
            // vanilla wrote nothing here (the element of an empty list): the codec says it all
            Shape made = shapeOf(codec, "", NEW_DEPTH);
            if (made != null) {
                int count = shape.count;
                shape.mergeFrom(made);
                copyReferences(made, shape);
                shape.count = count;
                return;
            }
        }
        CodecType.Dispatch dispatch = dispatch(codec);
        CodecType.Ref dispatchRef = dispatch == null ? null : ref(dispatch.type());
        if (dispatchRef != null && shape.dispatchRegistry == null && (shape.has(Shape.OBJECT) || shape.types == 0)) {
            shape.dispatchKey = dispatch.key();
            shape.dispatchRegistry = dispatchRef.kind();
            // The learned type fields name the type registry (complete from it, warn about unknown types), or the
            // names of the enum the type is read as.
            Reference types = typeReference(dispatchRef);
            List<String> names = typeNames(dispatch.type());
            if (shape.variants != null) {
                for (Map.Entry<String, Shape> variant : shape.variants.entrySet()) {
                    Shape typeField = variant.getValue().fields == null ? null
                            : variant.getValue().fields.get(shape.dispatchKey);
                    if (typeField == null || !Discriminators.keyOf(variant.getKey()).equals(shape.dispatchKey)) {
                        continue;
                    }
                    if (names != null) {
                        if (typeField.allowed == null
                                && (typeField.strings == null || Set.copyOf(names).containsAll(typeField.strings))) {
                            typeField.allowed = names;
                        }
                    } else if (typeField.reference == null || !typeField.reference.registry()) {
                        typeField.reference = types;
                    }
                }
            }
        }
        if (codec instanceof CodecType.KeyedMap keyed && (shape.has(Shape.OBJECT) || shape.types == 0)) {
            addKeys(shape, keyed, NEW_DEPTH);
        }
        if (shape.variants != null) {
            for (Map.Entry<String, Shape> variant : shape.variants.entrySet()) {
                String typeKey = Discriminators.keyOf(variant.getKey());
                boolean dispatched = typeKey.equals(shape.dispatchKey);
                String id = Discriminators.valueOf(variant.getKey());
                CodecType.Record exact = dispatched ? registered(shape.dispatchRegistry, id) : null;
                // a type registered with several forms (multi-noise: biomes or preset) picks one by the keys written
                CodecType forms = dispatched && exact == null ? registeredCodec(shape.dispatchRegistry, id) : null;
                CodecType.Record record = exact != null ? exact : match(variant.getValue(), typeKey, forms);
                applyObject(variant.getValue(), record, typeKey, depth);
                otherForms(variant.getValue(), forms, record, depth);
            }
        }
        if (shape.fields != null || (codec != null && shape.has(Shape.OBJECT))) {
            // an empty object ({"potion_contents": {}}) still gets the fields its codec reads
            CodecType.Record record = match(shape, null, codec);
            // no record: the keys may be a map's free names ("targets": {"swap": {…}}), each value what the map reads
            applyObject(shape, record, null, depth, record == null ? mapValue(codec) : null);
            otherForms(shape, codec, record, depth);
        }
        if (shape.any != null) {
            apply(shape.any, mapValue(codec), depth + 1);
        } else if (codec != null && shape.has(Shape.OBJECT) && (shape.fields == null || shape.fields.isEmpty())
                && mapValue(codec) != null) {
            // an empty map ({"map_decorations": {}}): its values are what the codec reads
            Shape any = shapeOf(mapValue(codec), "", NEW_DEPTH - 1);
            if (any != null) {
                shape.any = any;
            }
        }
        if (shape.items != null) {
            apply(shape.items, listElement(codec), depth + 1);
        } else if (codec != null && shape.has(Shape.OBJECT) && listElement(codec) != null) {
            // the codec also reads a list here (a text component), which vanilla never wrote
            Shape items = shapeOf(listElement(codec), "", NEW_DEPTH - 1);
            if (items != null) {
                shape.items = items;
                shape.types |= Shape.ARRAY;
            }
        }
        if (codec instanceof CodecType.Union && shape.types != 0 && !shape.has(Shape.OBJECT) && shape.reference == null) {
            // the codec also reads an object here, which vanilla never wrote (slot_drop_chances: a number or a map
            // of slots): its fields complete too
            List<CodecType.Record> forms = new ArrayList<>();
            collectRecords(codec, forms, 0);
            for (CodecType.Record form : forms) {
                form.fields().forEach((name, type) -> {
                    if (shape.fields == null || !shape.fields.containsKey(name)) {
                        Shape added = shapeOf(type, name, NEW_DEPTH);
                        put(shape, name, added != null ? added : new Shape());
                    }
                });
                shape.types |= Shape.OBJECT;
            }
        }
        if (shape.reference == null && shape.has(Shape.STRING)) {
            CodecType.Ref ref = ref(codec);
            if (ref != null) {
                shape.reference = reference(ref);
            }
        }
        constrain(shape, codec);
    }

    /**
     * The numbers and names the codec accepts at a learned position. Names only where vanilla wrote nothing else: what
     * vanilla writes is valid, so a learned string outside the names means the names were misread.
     */
    private static void constrain(Shape shape, CodecType codec) {
        if (codec == null) {
            return;
        }
        if (shape.range == null && shape.has(Shape.NUMBER)) {
            shape.range = CodecType.rangeOf(codec);
        }
        if (shape.allowed == null && shape.reference == null && shape.has(Shape.STRING) && !shape.manyStrings) {
            List<String> names = CodecType.namesOf(codec);
            if (names != null && (shape.strings == null || Set.copyOf(names).containsAll(shape.strings))) {
                shape.allowed = names;
            }
        }
    }

    /**
     * The fields of the forms of an either vanilla never wrote: a multi-noise biome source reads {@code preset} or
     * {@code biomes}, a post effect input a target or a texture. The game reads either, so both complete.
     */
    private void otherForms(Shape object, CodecType codec, CodecType.Record written, int depth) {
        List<CodecType.Record> forms = new ArrayList<>();
        collectRecords(codec, forms, 0);
        if (forms.size() < 2) {
            return;
        }
        for (CodecType.Record form : forms) {
            if (form == written) {
                continue;
            }
            form.fields().forEach((name, type) -> {
                Shape field = object.fields == null ? null : object.fields.get(name);
                if (field == null) {
                    Shape added = shapeOf(type, name, NEW_DEPTH);
                    put(object, name, added != null ? added : new Shape());
                } else if (written == null || !written.fields().containsKey(name)) {
                    apply(field, named(type, name), depth + 1);
                }
            });
        }
        object.types |= Shape.OBJECT;
    }

    private void applyObject(Shape object, CodecType.Record record, String typeKey, int depth) {
        applyObject(object, record, typeKey, depth, null);
    }

    /** {@code values}: what each key reads when the object is a map rather than a record. */
    private void applyObject(Shape object, CodecType.Record record, String typeKey, int depth, CodecType values) {
        if (record != null) {
            markInlined(object, record);
            record.fields().forEach((name, type) -> {
                if (name.equals(typeKey)) {
                    return;
                }
                Shape field = object.fields == null ? null : object.fields.get(name);
                if (field == null) {
                    // a field whose codec is not read is still a key the game reads
                    Shape added = shapeOf(type, name, NEW_DEPTH);
                    put(object, name, added != null ? added : new Shape());
                } else {
                    apply(field, named(type, name), depth + 1);
                }
            });
        }
        if (object.fields != null) {
            for (Map.Entry<String, Shape> field : List.copyOf(object.fields.entrySet())) {
                if (record == null || !record.fields().containsKey(field.getKey())) {
                    apply(field.getValue(), record == null ? values : null, depth + 1);
                }
            }
        }
    }

    /**
     * The record that describes an object: the one its codec is, else the one that fits its keys. The type key of a
     * variant is left out, since the dispatching codec adds it.
     */
    private CodecType.Record match(Shape object, String typeKey, CodecType codec) {
        List<CodecType.Record> own = new ArrayList<>();
        collectRecords(codec, own, 0);
        Set<String> keys = new HashSet<>(object.fields == null ? Set.of() : object.fields.keySet());
        if (typeKey != null) {
            keys.remove(typeKey);
        }
        CodecType.Dispatch dispatch = typeKey == null ? dispatch(codec) : null;
        CodecType.Ref table = dispatch == null ? null : ref(dispatch.type());
        if (own.isEmpty() && table != null && variants.containsKey(table.kind())) {
            // an object that names no type: one of the types the codec dispatches to, picked by its keys
            variants.get(table.kind()).values().forEach(type -> collectRecords(type, own, 0));
            keys.remove(dispatch.key());
            if (own.size() == 1) {
                return own.getFirst();
            }
        }
        if (own.size() == 1) {
            return own.getFirst();
        }
        List<CodecType.Record> candidates = own.isEmpty() ? records : own;
        int minimum = own.isEmpty() ? 2 : 1;
        if (keys.size() < minimum) {
            return null;
        }
        CodecType.Record best = null;
        int bestMissing = Integer.MAX_VALUE;
        int bestExtra = Integer.MAX_VALUE;
        boolean ambiguous = false;
        int allowedMissing = keys.size() >= 5 ? 1 : 0;
        for (CodecType.Record record : candidates) {
            Set<String> fields = record.fields().keySet();
            int missing = 0;
            for (String key : keys) {
                if (!fields.contains(key)) {
                    missing++;
                }
            }
            if (missing > allowedMissing || keys.size() - missing < minimum) {
                continue;
            }
            int extra = 0;
            for (String field : fields) {
                if (!keys.contains(field) && !field.equals(typeKey)) {
                    extra++;
                }
            }
            if (missing < bestMissing || (missing == bestMissing && extra < bestExtra)) {
                best = record;
                bestMissing = missing;
                bestExtra = extra;
                ambiguous = false;
            } else if (missing == bestMissing && extra == bestExtra && !fields.equals(best.fields().keySet())) {
                ambiguous = true;
            }
        }
        return ambiguous ? null : best;
    }

    /** The codec the game registers for type {@code id} of {@code registry}, or null. */
    private CodecType registeredCodec(String registry, String id) {
        Map<String, CodecType> types = registry == null ? null : variants.get(registry);
        return types == null ? null : types.get(id);
    }

    /** The record the game registers for type {@code id} of {@code registry}, or null. */
    private CodecType.Record registered(String registry, String id) {
        Map<String, CodecType> types = registry == null ? null : variants.get(registry);
        List<CodecType.Record> found = new ArrayList<>();
        collectRecords(types == null ? null : types.get(id), found, 0);
        return found.size() == 1 ? found.getFirst() : null;
    }

    /** A text component spelled out, when the game's text codec is known; any other codec as it is. */
    private CodecType expand(CodecType codec) {
        return codec instanceof CodecType.Text && text != null ? text : codec;
    }

    /**
     * The names a dispatching codec's type is read as, when it is an enum ({@code "action": "run_command"}) rather than
     * an id: its type codec has a form with names. Null for ids.
     */
    private static List<String> typeNames(CodecType typeCodec) {
        List<CodecType> forms = typeCodec instanceof CodecType.Union(List<CodecType> members) ? members : List.of(typeCodec);
        for (CodecType form : forms) {
            if (form instanceof CodecType.Plain plain && !plain.values().isEmpty() && !plain.open()) {
                return plain.values();
            }
        }
        return null;
    }

    /**
     * A record with a dispatch inlined ({@code select}'s {@code "property"}): its objects are also variants of that
     * dispatch's table, picked by the key, like objects at a dispatching position.
     */
    private void markInlined(Shape object, CodecType.Record record) {
        if (object.dispatchRegistry != null) {
            return;
        }
        record.inlined().forEach((key, type) -> {
            CodecType.Ref ref = ref(type);
            if (object.dispatchRegistry == null && ref != null && variants.containsKey(ref.kind())) {
                object.dispatchKey = key;
                object.dispatchRegistry = ref.kind();
            }
        });
    }

    /** The dispatch a codec is, or one of its forms is. */
    private static CodecType.Dispatch dispatch(CodecType codec) {
        return switch (codec) {
            case CodecType.Dispatch dispatch -> dispatch;
            case CodecType.Union(List<CodecType> members) -> {
                for (CodecType member : members) {
                    if (member instanceof CodecType.Dispatch dispatch) {
                        yield dispatch;
                    }
                }
                yield null;
            }
            case null, default -> null;
        };
    }

    private static void collectRecords(CodecType codec, List<CodecType.Record> found, int depth) {
        if (depth > 4) {
            return;
        }
        switch (codec) {
            case CodecType.Record record -> {
                if (!found.contains(record)) {
                    found.add(record);
                }
            }
            case CodecType.Union(List<CodecType> members) -> members.forEach(m -> collectRecords(m, found, depth + 1));
            case null, default -> {
            }
        }
    }

    private static CodecType listElement(CodecType codec) {
        return switch (codec) {
            case CodecType.ListOf(CodecType element) -> element;
            case CodecType.Union(List<CodecType> members) -> {
                List<CodecType> elements = new ArrayList<>();
                for (CodecType member : members) {
                    if (member instanceof CodecType.ListOf(CodecType element)) {
                        elements.add(element);
                    }
                }
                yield elements.isEmpty() ? null : CodecType.union(elements);
            }
            case null, default -> null;
        };
    }

    private static CodecType mapValue(CodecType codec) {
        return switch (codec) {
            case CodecType.MapOf(CodecType value) -> value;
            case CodecType.KeyedMap(CodecType.Ref _, CodecType values) when values != null -> values;
            case CodecType.Union(List<CodecType> members) -> members.stream()
                    .filter(m -> m instanceof CodecType.MapOf).map(m -> ((CodecType.MapOf) m).value())
                    .findFirst().orElse(null);
            case null, default -> null;
        };
    }

    /** The id a string here names: a registry reference, a single id of the codec, or an id inside a list. */
    private static CodecType.Ref ref(CodecType codec) {
        return switch (codec) {
            case CodecType.Ref ref -> ref;
            case CodecType.Union(List<CodecType> members) -> {
                for (CodecType member : members) {
                    if (member instanceof CodecType.Ref ref) {
                        yield ref;
                    }
                }
                yield null;
            }
            case null, default -> null;
        };
    }

    /**
     * Resource pack folders of JSON files a plain id field named after them names ({@code "atlas": "minecraft:blocks"} of
     * a text component's sprite → {@code assets/atlases}): the folder itself, or its singular. Data pack kinds of the
     * same name win.
     */
    void nameAssetFolders(Collection<String> folders) {
        for (String folder : folders) {
            String kind = AssetKinds.PREFIX + folder;
            kindsByName.putIfAbsent(folder, kind);
            if (folder.endsWith("es")) {
                kindsByName.putIfAbsent(folder.substring(0, folder.length() - 2), kind);
            }
            if (folder.endsWith("s")) {
                kindsByName.putIfAbsent(folder.substring(0, folder.length() - 1), kind);
            }
        }
    }

    /**
     * A plain id field named after a data pack kind ({@code "function": "my_pack:reward"}) names that kind: some codecs
     * read references as bare ids ({@code Identifier.CODEC.fieldOf("function")}).
     */
    private CodecType named(CodecType type, String fieldName) {
        if (type instanceof CodecType.Plain plain && plain.identifier() && (plain.types() & Shape.STRING) != 0) {
            String kind = kindsByName.get(fieldName);
            if (kind != null) {
                return new CodecType.Ref(kind, false);
            }
        }
        if (type instanceof CodecType.ListOf(CodecType element)) {
            String singular = fieldName.endsWith("s") ? fieldName.substring(0, fieldName.length() - 1) : fieldName;
            CodecType inner = named(element, singular);
            return inner == element ? type : new CodecType.ListOf(inner);
        }
        return type;
    }

    private Reference reference(CodecType.Ref ref) {
        if (ref.kind().startsWith("mapper:")
                || (!registries.registries().containsKey(ref.kind()) && variants.containsKey(ref.kind()))) {
            return typeReference(ref);
        }
        return new Reference(ref.kind(), registries.registries().containsKey(ref.kind()), ref.tags(), false, false,
                ref.tagIds());
    }

    /**
     * The type key of a dispatching codec: strict when its types are a registry of {@code registries.json}, which lists
     * every type the game knows (data packs cannot add types), so a misspelled type is worth a warning. Types the
     * report leaves out (the client's: id mappers before 26.4, client registries since) are complete when the game's
     * code registered them.
     */
    private Reference typeReference(CodecType.Ref ref) {
        boolean complete = !registries.entries(ref.kind()).isEmpty() || variants.containsKey(ref.kind());
        return new Reference(ref.kind(), complete, false, complete);
    }

    /** A shape for a value of {@code codec} that vanilla never wrote; null when the codec says nothing useful. */
    Shape shapeOf(CodecType codec) {
        return shapeOf(codec, "", NEW_DEPTH);
    }

    /** A shape for a field vanilla never wrote, {@code depth} levels deep; null when the codec says nothing useful. */
    private Shape shapeOf(CodecType codec, String name, int depth) {
        CodecType type = named(expand(codec), name);
        Shape shape = new Shape();
        switch (type) {
            case CodecType.Plain plain -> {
                shape.types = plain.types();
                shape.range = plain.range();
                shape.allowed = plain.values().isEmpty() || plain.open() ? null : plain.values();
            }
            case CodecType.Ref ref -> {
                shape.types = Shape.STRING;
                shape.reference = reference(ref);
            }
            case CodecType.ListOf(CodecType element) -> {
                shape.types = Shape.ARRAY;
                // a list of names or ids costs nothing however deep (a select case's "when": ["gui", "fixed"])
                boolean leaf = expand(element) instanceof CodecType.Plain || expand(element) instanceof CodecType.Ref;
                Shape items = depth > 0 || leaf ? shapeOf(element, name, Math.max(depth - 1, 0)) : null;
                if (items != null) {
                    shape.items = items;
                }
            }
            case CodecType.MapOf(CodecType value) -> {
                shape.types = Shape.OBJECT;
                Shape any = depth > 0 ? shapeOf(value, "", depth - 1) : null;
                if (any != null) {
                    shape.any = any;
                }
            }
            case CodecType.Record record -> {
                shape.types = Shape.OBJECT;
                markInlined(shape, record);
                if (depth > 0) {
                    record.fields().forEach((field, fieldType) -> {
                        Shape child = shapeOf(fieldType, field, depth - 1);
                        put(shape, field, child != null ? child : new Shape());
                    });
                }
            }
            case CodecType.KeyedMap keyed -> {
                shape.types = Shape.OBJECT;
                addKeys(shape, keyed, depth);
            }
            case CodecType.Dispatch(String key, CodecType typeCodec) -> {
                shape.types = Shape.OBJECT;
                CodecType.Ref ref = ref(typeCodec);
                Shape typeField = shape.field(key);
                typeField.types = Shape.STRING;
                List<String> names = typeNames(typeCodec);
                if (names != null) {
                    typeField.allowed = names;
                }
                if (ref != null) {
                    if (names == null) {
                        typeField.reference = typeReference(ref);
                    }
                    shape.dispatchKey = key;
                    shape.dispatchRegistry = ref.kind();
                }
            }
            case CodecType.Union(List<CodecType> members) -> {
                for (CodecType member : members) {
                    Shape part = shapeOf(member, name, depth);
                    if (part != null) {
                        Reference keep = shape.reference;
                        shape.mergeFrom(part);
                        copyReferences(part, shape);
                        shape.reference = keep != null ? keep : part.reference;
                    }
                }
                if (shape.types == 0) {
                    return null;
                }
                shape.range = shape.has(Shape.NUMBER) ? CodecType.rangeOf(type) : null;
                shape.allowed = shape.reference == null && shape.has(Shape.STRING) ? CodecType.namesOf(type) : null;
            }
            default -> {
                return null;
            }
        }
        return shape;
    }

    /**
     * The keys of an object keyed by a registry ({@link CodecType.KeyedMap}): one field per entry the game registered a
     * codec for, with what that codec reads. Keys the shape already has are left as learned.
     */
    private void addKeys(Shape object, CodecType.KeyedMap keyed, int depth) {
        Map<String, CodecType> entries = variants.get(keyed.keys().kind());
        // entries of entries fan out (an entity predicate holds item predicates holding entity predicates): one level only
        if (entries == null || depth <= 1) {
            return;
        }
        entries.forEach((id, codec) -> {
            if (object.fields == null || !object.fields.containsKey(id)) {
                Shape child = shapeOf(codec, "", depth - 2);
                if (child != null) {
                    // built from the codec: matching it again by its keys would expand it again, without end
                    markVisited(child);
                    put(object, id, child);
                }
            }
        });
    }

    private void markVisited(Shape shape) {
        if (!visited.add(shape)) {
            return;
        }
        if (shape.fields != null) {
            shape.fields.values().forEach(this::markVisited);
        }
        if (shape.variants != null) {
            shape.variants.values().forEach(this::markVisited);
        }
        if (shape.items != null) {
            markVisited(shape.items);
        }
        if (shape.any != null) {
            markVisited(shape.any);
        }
    }

    private static void put(Shape object, String key, Shape value) {
        if (object.fields == null) {
            object.fields = new TreeMap<>();
        }
        object.fields.put(key, value);
    }

    /** {@link Shape#mergeFrom} does not carry references (they are resolved after learning); this does. */
    private static void copyReferences(Shape from, Shape to) {
        if (to.reference == null) {
            to.reference = from.reference;
        }
        if (from.fields != null && to.fields != null) {
            from.fields.forEach((key, field) -> {
                Shape target = to.fields.get(key);
                if (target != null) {
                    copyReferences(field, target);
                }
            });
        }
        if (from.items != null && to.items != null) {
            copyReferences(from.items, to.items);
        }
        if (from.any != null && to.any != null) {
            copyReferences(from.any, to.any);
        }
    }
}
