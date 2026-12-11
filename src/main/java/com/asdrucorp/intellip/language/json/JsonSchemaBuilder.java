package com.asdrucorp.intellip.language.json;

import com.asdrucorp.intellip.language.DataPackContents;
import com.asdrucorp.intellip.language.DataPackLayout;
import com.asdrucorp.intellip.language.DataResources;
import com.asdrucorp.intellip.language.RegistryData;
import com.google.gson.JsonElement;
import com.google.gson.JsonPrimitive;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;

/**
 * Learns a {@link JsonSchema} from the vanilla data pack: {@link #add} every JSON file of the {@code data/} folder of the
 * game jar, then {@link #build} with the version's registries.
 *
 * <p>Each file is merged into the shape of its kind ({@link DataPackLayout#locate}), position by position. When all
 * files are in, every position that holds strings is matched against the registries of {@code registries.json} and
 * the vanilla resources of every data pack kind: a position whose strings are (nearly) all items names the item
 * registry, one whose strings are loot tables names loot tables. That is what lets completion offer every item where
 * vanilla wrote a few, and every recipe serializer where vanilla wrote {@code "type": "minecraft:crafting_shaped"}.
 *
 * <p>Not thread-safe; build once on a worker thread.
 */
public final class JsonSchemaBuilder {

    /** Deeper values are not learned (deep worldgen trees); the variant index still covers them. */
    static final int MAX_DEPTH = 48;
    /** An object position with more keys than this, most of them rare, is a map of free names. */
    static final int MAP_KEYS = 48;

    /** The names a map of components has: a field of a record, or a key of an object keyed by entity sub predicates. */
    private static final List<String> COMPONENT_KEYS = List.of("components", "minecraft:components");
    private static final List<String> PREDICATE_KEYS = List.of("predicates", "minecraft:predicates");

    private final DataPackLayout layout;
    private final Map<String, Shape> roots = new HashMap<>();
    /** The shape of an item's data components, from the data generator's item components report. */
    private final Shape itemComponents = new Shape();
    private final TextureVariables.Collector textureVariables = new TextureVariables.Collector();
    /** The keys that split learned objects into variants. */
    private List<String> discriminators = Discriminators.KEYS;
    private List<CodecType.Record> codecRecords = List.of();
    private Map<String, CodecType> codecRoots = Map.of();
    private Map<String, String> argumentKinds = Map.of();
    private Map<String, Map<String, CodecType>> codecVariants = Map.of();
    private Map<String, CodecType> codecFolders = Map.of();
    /** What each item data component reads, by name without namespace, from the game's {@code DataComponents}. */
    private Map<String, CodecType> componentCodecs = Map.of();
    /** What a text component is, spelled out from the game's text codec; null when unknown. */
    private CodecType textCodec;
    private Map<String, Map<String, CodecType>> textVariants = Map.of();
    private int files;

    public JsonSchemaBuilder(DataPackLayout layout) {
        this.layout = layout;
    }

    /**
     * Learns one vanilla file. Tags and files outside a kind folder are ignored.
     *
     * @param dataPath the file's path relative to {@code data/}, e.g. {@code minecraft/loot_table/blocks/stone.json}
     */
    public void add(String dataPath, JsonElement json) {
        if (!dataPath.endsWith(".json")) {
            return;
        }
        layout.locate(dataPath).filter(file -> !file.tag()).ifPresent(file -> {
            merge(roots.computeIfAbsent(file.kind().id(), k -> new Shape()), json, 0);
            files++;
        });
    }

    /**
     * Learns one vanilla resource pack file of the client jar, into the kind of its folder ({@link AssetKinds}).
     *
     * @param assetPath the file's path relative to {@code assets/}, e.g. {@code minecraft/models/block/stone.json}
     */
    public void addAsset(String assetPath, JsonElement json) {
        if (!assetPath.endsWith(".json") && !assetPath.endsWith(".mcmeta")) {
            return;
        }
        textureVariables.add(assetPath, json);
        AssetKinds.ofAssetPath(assetPath).ifPresent(kind -> {
            merge(roots.computeIfAbsent(kind, k -> new Shape()), json, 0);
            files++;
        });
    }

    /**
     * Learns the default data components of one item: the {@code components} object of a file of the data generator's
     * {@code reports/minecraft/components/item/} folder. Every {@code components} object in the learned files then
     * knows every component and its value shape (vanilla loot tables alone only ever set a few). Defaults show what a
     * component looks like, not what it must be, so they never make a position strict.
     */
    public void addItemComponents(JsonElement components) {
        merge(itemComponents, components, 0);
    }

    /**
     * The codec of each item data component ({@code custom_name} → text), by name without namespace, as
     * {@code GameComponents.itemComponents} reads them. Components no item has by default ({@code custom_name},
     * {@code custom_data}, {@code unbreakable} …) are not in the item components report: these codecs give them a shape.
     */
    public void addItemComponentCodecs(Map<String, CodecType> codecs) {
        this.componentCodecs = Map.copyOf(codecs);
    }

    /**
     * Adds what the game's codecs say ({@link com.asdrucorp.intellip.language.bytecode.GameCodecs}): every record codec
     * and the root codec of the kinds the code pairs with one. After learning, each learned object is paired with its
     * record and gets the fields and references vanilla never shows ({@link CodecAligner}); kinds without vanilla files
     * get a root from their codec.
     */
    public void addCodecs(List<CodecType.Record> records, Map<String, CodecType> roots) {
        addCodecs(records, roots, Map.of());
    }

    /**
     * Like {@link #addCodecs(List, Map)}, with the codec of each type of the game's dispatching codecs, by type registry
     * then type id: they become the schema's variant tables, so an object of type {@code minecraft:add} in a float
     * provider is read as a float provider's {@code add}, wherever it is.
     */
    public void addCodecs(List<CodecType.Record> records, Map<String, CodecType> roots,
                          Map<String, Map<String, CodecType>> variants) {
        addCodecs(records, roots, variants, Map.of());
    }

    /**
     * Like {@link #addCodecs(List, Map, Map)}, with the codec the files of each folder are read with ({@code items} →
     * the client's item definition codec): the root of that folder's kind, for data packs and resource packs alike.
     */
    public void addCodecs(List<CodecType.Record> records, Map<String, CodecType> roots,
                          Map<String, Map<String, CodecType>> variants, Map<String, CodecType> folders) {
        this.codecRecords = List.copyOf(records);
        this.codecRoots = Map.copyOf(roots);
        this.codecVariants = Map.copyOf(variants);
        this.codecFolders = Map.copyOf(folders);
        this.discriminators = discriminators(records, roots, variants, folders);
    }

    /**
     * The kind each argument parser whose codec was added as root {@link JsonSchema#argumentKind} reads inline
     * ({@code minecraft:loot_modifier} → {@code minecraft:item_modifier}). Such a root is kept only where it takes a form
     * the kind's own root does not (a list of functions); otherwise the kind's root, learned from vanilla too, serves.
     */
    public void addArgumentKinds(Map<String, String> kinds) {
        this.argumentKinds = Map.copyOf(kinds);
    }

    /** Drops the argument roots that add no form to their kind's root, and those of no known kind. */
    private void pruneArgumentRoots() {
        roots.keySet().removeIf(key -> {
            if (!key.startsWith(JsonSchema.argumentKind(""))) {
                return false;
            }
            String kind = argumentKinds.get(key.substring(JsonSchema.argumentKind("").length()));
            if (kind == null) {
                return true;
            }
            Shape own = roots.get(kind);
            return own != null && (roots.get(key).types & ~own.types) == 0;
        });
    }

    /**
     * The keys objects name their type with: {@link Discriminators#KEYS}, then every other key a dispatching codec
     * uses whose types the game registers ({@code processor_type}, {@code predicate_type}). Vanilla files learned after
     * the codecs are added are split by these too, so each type keeps what vanilla writes for it. Dispatches without a
     * table (a block state's {@code id}: thousands of blocks) do not split.
     */
    private static List<String> discriminators(List<CodecType.Record> records, Map<String, CodecType> roots,
                                               Map<String, Map<String, CodecType>> variants,
                                               Map<String, CodecType> folders) {
        Set<String> keys = new LinkedHashSet<>(Discriminators.KEYS);
        Set<CodecType> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        Deque<CodecType> pending = new ArrayDeque<>(records);
        pending.addAll(roots.values());
        pending.addAll(folders.values());
        variants.values().forEach(types -> pending.addAll(types.values()));
        while (!pending.isEmpty()) {
            CodecType codec = pending.pop();
            if (!seen.add(codec)) {
                continue;
            }
            switch (codec) {
                case CodecType.Dispatch(String key, CodecType type) -> {
                    if (type instanceof CodecType.Ref ref && variants.containsKey(ref.kind())) {
                        keys.add(key);
                    }
                }
                case CodecType.Record record -> pending.addAll(record.fields().values());
                case CodecType.ListOf(CodecType element) -> pending.push(element);
                case CodecType.MapOf(CodecType value) -> pending.push(value);
                case CodecType.Union(List<CodecType> members) -> pending.addAll(members);
                case CodecType.Variants(String _, Map<String, CodecType> forms) -> pending.addAll(forms.values());
                default -> {
                }
            }
        }
        return List.copyOf(keys);
    }

    /**
     * What the game's text component codec reads ({@code ComponentInfo.jsonCodecs}): wherever a codec reads a text
     * component ({@link CodecType#TEXT}), the position dispatches on its content type over {@code variants} and its
     * events on their action, so every key and action completes, not only those vanilla files use.
     *
     * @param text     what a text component is
     * @param variants its variant tables, by table then type id
     */
    public void addTextComponents(CodecType text, Map<String, Map<String, CodecType>> variants) {
        this.textCodec = text;
        this.textVariants = Map.copyOf(variants);
    }

    /** The game's dispatching codecs and the text component tables. */
    private Map<String, Map<String, CodecType>> allVariants() {
        if (textVariants.isEmpty()) {
            return codecVariants;
        }
        Map<String, Map<String, CodecType>> all = new HashMap<>(codecVariants);
        textVariants.forEach(all::putIfAbsent);
        return all;
    }

    /** Number of files learned so far. */
    public int files() {
        return files;
    }

    /**
     * The schema of everything added, with the strings of each position matched against {@code registries} and the
     * vanilla resources in {@code vanilla}.
     */
    public JsonSchema build(RegistryData registries, DataResources vanilla) {
        return build(registries, vanilla, DataPackContents.EMPTY);
    }

    /**
     * Like {@link #build(RegistryData, DataResources)}; resource pack files are also matched against the vanilla assets
     * of the client jar ({@code assets}, paths relative to {@code assets/}): a model's texture names a texture, its
     * parent a model.
     */
    public JsonSchema build(RegistryData registries, DataResources vanilla, DataPackContents assets) {
        Resolver resolver = new Resolver(registries, vanilla, DataPackContents.EMPTY);
        Resolver assetResolver = assets.isEmpty() ? resolver : new Resolver(registries, vanilla, assets);
        Set<Shape> done = Collections.newSetFromMap(new IdentityHashMap<>());
        Set<Shape> componentTargets = Collections.newSetFromMap(new IdentityHashMap<>());
        addEveryComponent(registries);
        if (itemComponents.count > 0) {
            markDefaults(itemComponents);
            List<Shape> targets = new ArrayList<>();
            roots.values().forEach(root -> componentMaps(root, targets));
            targets.forEach(this::mergeComponents);
            componentTargets.addAll(targets);
        }
        AssetFolders folders = assets.isEmpty() ? null : new AssetFolders(assets);
        for (Map.Entry<String, Shape> root : roots.entrySet()) {
            if (folders != null && root.getKey().startsWith(AssetKinds.PREFIX)) {
                // before maps collapse: each key of a map (equipment layers) is still a field of its own
                learnAssetFolders(root.getValue(), new ArrayDeque<>(), folders);
            }
            collapseMaps(root.getValue(), componentTargets);
            // data pack files name resource pack files too (a variant's texture, an advancement's background)
            resolve(root.getValue(), "", "", assetResolver, done);
        }
        Map<String, Map<String, Shape>> tables = Map.of();
        if (!codecRecords.isEmpty() || !codecRoots.isEmpty() || !codecVariants.isEmpty() || !codecFolders.isEmpty()
                || textCodec != null) {
            Map<String, CodecType> kindRoots = new HashMap<>(codecRoots);
            codecFolders.forEach((folder, codec) -> kindRoots.putIfAbsent(AssetKinds.PREFIX + folder, codec));
            for (DataPackLayout.Kind kind : layout.kinds()) {
                CodecType codec = kind.folder() == null ? null : codecFolders.get(kind.folder());
                if (codec != null) {
                    kindRoots.putIfAbsent(kind.id(), codec);
                }
            }
            CodecAligner aligner = new CodecAligner(codecRecords, kindRoots, allVariants(), registries, layout,
                    textCodec);
            aligner.nameAssetFolders(jsonAssetFolders(assets));
            aligner.align(roots);
            aligner.addMissingRoots(roots);
            pruneArgumentRoots();
            tables = aligner.tables();
            completeComponents(roots.values(), tables, componentTargets, resolver, done);
        }
        if (itemComponents.count > 0) {
            // the components of an item stack in a command (give @s stone[max_stack_size=1]), read as one object
            Shape components = new Shape();
            components.types = Shape.OBJECT;
            mergeComponents(components);
            // an equippable's asset_id names a resource pack file
            resolve(components, "components", "", assetResolver, done);
            roots.put(JsonSchema.ITEM_COMPONENTS, components);
        }
        // the copies of components, predicates and keyed maps above become one shared subtree each
        ShapeInterner.intern(roots, tables);
        return new JsonSchema(roots, tables, textureVariables.build());
    }

    /**
     * The game's codecs add {@code components} fields vanilla never wrote (a recipe result, an item predicate, a loot
     * function nobody uses), but read the map of components only as "something keyed by component ids". Those positions
     * get every component and its value shape too, and item predicates get one entry per component predicate type
     * ({@code predicates}), so no position that holds components is left without them. Runs after the codecs, because
     * only they know the positions vanilla files never reach.
     */
    private void completeComponents(Collection<Shape> rootShapes, Map<String, Map<String, Shape>> tables,
                                    Set<Shape> merged, Resolver resolver, Set<Shape> done) {
        List<Shape> owners = new ArrayList<>();
        Set<Shape> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        rootShapes.forEach(root -> componentOwners(root, owners, seen));
        tables.values().forEach(types -> types.values().forEach(shape -> componentOwners(shape, owners, seen)));
        Map<String, Shape> predicateTypes = tables.getOrDefault("minecraft:data_component_predicate_type", Map.of());
        for (Shape owner : owners) {
            for (String key : COMPONENT_KEYS) {
                Shape components = owner.fields.get(key);
                if (components != null && itemComponents.count > 0 && !merged.contains(components)) {
                    components.types = (components.types & ~Shape.STRING) | Shape.OBJECT;
                    mergeComponents(components);
                    merged.add(components);
                    resolve(components, key, "", resolver, done);
                }
            }
            for (String key : PREDICATE_KEYS) {
                Shape predicates = owner.fields.get(key);
                if (predicates != null && !predicateTypes.isEmpty()) {
                    predicates.types = (predicates.types & ~Shape.STRING) | Shape.OBJECT;
                    predicateTypes.forEach((id, shape) -> {
                        if (predicates.fields == null || !predicates.fields.containsKey(id)) {
                            predicates.field(id).mergeFrom(shape);
                        }
                    });
                }
            }
        }
        completeNested(merged, predicateTypes);
    }

    /**
     * Component values hold components and predicates of their own (the block predicates of {@code can_break} test block
     * entity components). A full copy there would hold itself again without end, so those positions get the names only:
     * every key with its type and reference, nothing below it.
     */
    private void completeNested(Set<Shape> merged, Map<String, Shape> predicateTypes) {
        List<Shape> owners = new ArrayList<>();
        Set<Shape> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        merged.forEach(components -> children(components).forEach(value -> componentOwners(value, owners, seen)));
        for (Shape owner : owners) {
            for (String key : COMPONENT_KEYS) {
                Shape components = owner.fields.get(key);
                if (components != null && !merged.contains(components) && itemComponents.fields != null) {
                    addNames(components, itemComponents.fields);
                }
            }
            for (String key : PREDICATE_KEYS) {
                Shape predicates = owner.fields.get(key);
                if (predicates != null && !predicateTypes.isEmpty()) {
                    addNames(predicates, predicateTypes);
                }
            }
        }
    }

    private static void addNames(Shape object, Map<String, Shape> entries) {
        object.types = (object.types & ~Shape.STRING) | Shape.OBJECT;
        entries.forEach((name, entry) -> {
            if (object.fields == null || !object.fields.containsKey(name)) {
                Shape field = object.field(name);
                field.types = entry.types;
                field.reference = lenient(entry.reference);
                field.dispatchKey = entry.dispatchKey;
                field.dispatchRegistry = entry.dispatchRegistry;
            }
        });
    }

    /** Collects the objects that hold a {@code components} field, without looking inside the components. */
    private static void componentOwners(Shape shape, List<Shape> found, Set<Shape> seen) {
        if (!seen.add(shape)) {
            return;
        }
        boolean owner = false;
        if (shape.fields != null) {
            for (String key : COMPONENT_KEYS) {
                owner |= shape.fields.containsKey(key);
            }
            for (String key : PREDICATE_KEYS) {
                owner |= shape.fields.containsKey(key);
            }
        }
        if (owner) {
            found.add(shape);
        }
        Set<Shape> held = Collections.newSetFromMap(new IdentityHashMap<>());
        if (shape.fields != null) {
            COMPONENT_KEYS.forEach(key -> held.add(shape.fields.get(key)));
        }
        children(shape).stream().filter(child -> !held.contains(child))
                .forEach(child -> componentOwners(child, found, seen));
    }

    /**
     * Gives the item components shape every component of the registry {@code minecraft:data_component_type}, not only
     * those some item has by default: each with the shape its codec reads where it is known, else as a bare key. Like
     * the defaults, these never make a position strict.
     */
    private void addEveryComponent(RegistryData registries) {
        Set<String> names = new TreeSet<>(registries.entries("minecraft:data_component_type"));
        componentCodecs.keySet().forEach(name -> names.add(name.contains(":") ? name : "minecraft:" + name));
        if (names.isEmpty()) {
            return;
        }
        CodecAligner aligner = new CodecAligner(codecRecords, Map.of(), allVariants(), registries, layout, textCodec);
        for (String name : names) {
            CodecType codec = componentCodecs.get(name.startsWith("minecraft:") ? name.substring(10) : name);
            if (itemComponents.fields != null && itemComponents.fields.containsKey(name)) {
                // a default value shows only what some item has ({"potion": …}): the codec adds the rest
                if (codec != null) {
                    aligner.apply(itemComponents.fields.get(name), codec);
                }
                continue;
            }
            Shape shape = codec == null ? null : aligner.shapeOf(codec);
            Shape field = itemComponents.field(name);
            if (shape != null) {
                field.mergeFrom(shape);
                copyReferences(field, shape);
            }
        }
        // at least one item: the components are merged into the positions that hold components
        itemComponents.count = Math.max(itemComponents.count, 1);
        itemComponents.types |= Shape.OBJECT;
    }

    /** Every item component into a position that holds components, with the references its codec gave. */
    private void mergeComponents(Shape target) {
        target.mergeFrom(itemComponents);
        copyReferences(target, itemComponents);
    }

    /**
     * Copies the references of {@code from} into {@code to}, never strict: {@link Shape#mergeFrom} leaves them out,
     * as learned references are resolved per position, but those of a codec hold wherever the value goes.
     */
    private static void copyReferences(Shape to, Shape from) {
        if (from.reference != null && to.reference == null) {
            to.reference = lenient(from.reference);
        }
        if (from.fields != null) {
            from.fields.forEach((key, field) -> copyReferences(to.field(key), field));
        }
        if (from.variants != null) {
            from.variants.forEach((key, variant) -> copyReferences(to.variant(key), variant));
        }
        if (from.items != null) {
            copyReferences(to.elements(), from.items);
        }
        if (from.any != null) {
            copyReferences(to.anyValue(), from.any);
        }
    }

    private static void markDefaults(Shape shape) {
        shape.defaults = true;
        children(shape).forEach(JsonSchemaBuilder::markDefaults);
    }

    /** Collects every {@code components} object below {@code shape}. */
    private static void componentMaps(Shape shape, List<Shape> found) {
        if (shape.fields != null) {
            Shape components = shape.fields.get("components");
            if (components != null && components.has(Shape.OBJECT)) {
                found.add(components);
            }
        }
        children(shape).forEach(child -> componentMaps(child, found));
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

    /**
     * Turns objects keyed by free names (advancement criteria are named by each advancement) into one "any key" shape,
     * so completion does not offer thousands of vanilla names as keys. Keys that are mostly rare mark such a map.
     */
    private static void collapseMaps(Shape shape, Set<Shape> components) {
        if (shape.fields != null) {
            shape.fields.values().forEach(field -> collapseMaps(field, components));
            long rare = shape.fields.values().stream().filter(field -> field.count <= 2).count();
            // components have many keys vanilla rarely writes, but they are fields, not free names
            if (shape.fields.size() > MAP_KEYS && rare * 2 > shape.fields.size() && !components.contains(shape)) {
                Shape any = shape.anyValue();
                shape.fields.values().forEach(any::mergeFrom);
                shape.fields = null;
            }
        }
        if (shape.variants != null) {
            shape.variants.values().forEach(variant -> collapseMaps(variant, components));
        }
        if (shape.items != null) {
            collapseMaps(shape.items, components);
        }
        if (shape.any != null) {
            collapseMaps(shape.any, components);
        }
    }

    private void merge(Shape shape, JsonElement json, int depth) {
        if (depth > MAX_DEPTH) {
            return;
        }
        shape.count++;
        if (json.isJsonObject()) {
            shape.types |= Shape.OBJECT;
            String variant = Discriminators.of(json.getAsJsonObject(), discriminators);
            Shape target = shape;
            if (variant != null) {
                target = shape.variant(variant);
                target.count++;
                target.types |= Shape.OBJECT;
            }
            for (Map.Entry<String, JsonElement> entry : json.getAsJsonObject().entrySet()) {
                merge(target.field(entry.getKey()), entry.getValue(), depth + 1);
            }
        } else if (json.isJsonArray()) {
            shape.types |= Shape.ARRAY;
            Shape items = shape.elements();
            for (JsonElement element : json.getAsJsonArray()) {
                merge(items, element, depth + 1);
            }
        } else if (json.isJsonNull()) {
            shape.types |= Shape.NULL;
        } else {
            JsonPrimitive primitive = json.getAsJsonPrimitive();
            if (primitive.isString()) {
                shape.types |= Shape.STRING;
                shape.addString(primitive.getAsString());
            } else if (primitive.isNumber()) {
                shape.types |= Shape.NUMBER;
            } else {
                shape.types |= Shape.BOOLEAN;
            }
        }
    }

    /** Sets the references of {@code shape} and below; {@code key} is the key the shape is the value of. */
    private static void resolve(Shape shape, String key, String parentKey, Resolver resolver, Set<Shape> done) {
        if (shape.variants != null) {
            // A type key is matched on the types of all variants together, not on each variant's single value.
            Map<String, List<String>> values = new LinkedHashMap<>();
            for (String variant : shape.variants.keySet()) {
                values.computeIfAbsent(Discriminators.keyOf(variant), k -> new ArrayList<>())
                        .add(Discriminators.valueOf(variant));
            }
            for (Map.Entry<String, List<String>> entry : values.entrySet()) {
                Reference reference = resolver.reference(entry.getKey(), key, entry.getValue());
                for (Map.Entry<String, Shape> variant : shape.variants.entrySet()) {
                    Shape typeField = variant.getValue().fields == null ? null
                            : variant.getValue().fields.get(entry.getKey());
                    if (typeField != null && Discriminators.keyOf(variant.getKey()).equals(entry.getKey())) {
                        typeField.reference = typeField.defaults ? lenient(reference) : reference;
                        done.add(typeField);
                    }
                }
            }
        }
        if (shape.strings != null && !done.contains(shape)) {
            Reference reference = resolver.reference(key, parentKey, shape.strings);
            // A learned folder wins over a match of same-named resource pack files ("minecraft:flame" is also the
            // particle file particles/flame.json); a data pack kind or registry every value is in wins over it (trim
            // material ids that equal equipment texture names)
            if (!AssetFolders.isTemplate(shape.reference)
                    || reference != null && AssetKinds.folder(reference.id()) == null) {
                shape.reference = shape.defaults ? lenient(reference) : reference;
            }
        }
        if (shape.fields != null) {
            shape.fields.forEach((name, field) -> resolve(field, name, key, resolver, done));
        }
        if (shape.variants != null) {
            shape.variants.values().forEach(variant -> resolve(variant, key, parentKey, resolver, done));
        }
        if (shape.items != null) {
            resolve(shape.items, key, parentKey, resolver, done);
        }
        if (shape.any != null) {
            resolve(shape.any, key, parentKey, resolver, done);
        }
    }

    /**
     * Resource pack files named by convention: a value that is the end of a file's path below a deeper folder of the
     * client jar ({@code "minecraft:flame"} in a particle is {@code textures/particle/flame.png}, an equipment layer's
     * {@code "minecraft:diamond"} under {@code humanoid} is {@code textures/entity/equipment/humanoid/diamond.png}).
     * Where nearly every vanilla value is found below one folder, the position names that folder: its reference is
     * {@code assets/<folder>}, with {@code {i}} for a folder that is the {@code i}-th enclosing key (0 the value's own).
     */
    private static void learnAssetFolders(Shape shape, Deque<String> keys, AssetFolders folders) {
        if (shape.strings != null && shape.reference == null) {
            shape.reference = folders.template(shape.strings, List.copyOf(keys));
        }
        if (shape.fields != null) {
            shape.fields.forEach((name, field) -> {
                keys.push(name);
                learnAssetFolders(field, keys, folders);
                keys.pop();
            });
        }
        if (shape.variants != null) {
            shape.variants.values().forEach(variant -> learnAssetFolders(variant, keys, folders));
        }
        if (shape.items != null) {
            learnAssetFolders(shape.items, keys, folders);
        }
        if (shape.any != null) {
            learnAssetFolders(shape.any, keys, folders);
        }
    }

    /** The vanilla resource pack files by the end of their path, for {@link #learnAssetFolders}. */
    static final class AssetFolders {

        /** {@code minecraft:flame} → the folders it is in below the namespace ({@code textures/particle}). */
        private final Map<String, Set<String>> folders = new HashMap<>();
        /** Every file as its whole path below the namespace: {@code minecraft:textures/entity/x.png}. */
        private final Set<String> paths = new HashSet<>();

        AssetFolders(DataPackContents assets) {
            for (String file : assets.files()) {
                String[] parts = file.split("/");
                int dot = parts[parts.length - 1].lastIndexOf('.');
                if (parts.length >= 3 && dot > 0 && !file.endsWith(".mcmeta")) {
                    paths.add(parts[0] + ":" + file.substring(parts[0].length() + 1));
                }
                if (parts.length < 4 || dot <= 0 || file.endsWith(".mcmeta")) {
                    continue;
                }
                parts[parts.length - 1] = parts[parts.length - 1].substring(0, dot);
                // the folder keeps at least two parts (textures/particle): one part is a plain asset folder
                for (int split = 3; split < parts.length; split++) {
                    String folder = String.join("/", Arrays.copyOfRange(parts, 1, split));
                    String rest = String.join("/", Arrays.copyOfRange(parts, split, parts.length));
                    folders.computeIfAbsent(parts[0] + ":" + rest, k -> new LinkedHashSet<>()).add(folder);
                }
            }
        }

        static boolean isTemplate(Reference reference) {
            String folder = reference == null ? null : AssetKinds.folder(reference.id());
            return folder != null && folder.indexOf('/') > 0;
        }

        /** The folder nearly every value is in, as a reference, or null. */
        Reference template(Collection<String> values, List<String> keys) {
            Map<String, Integer> votes = new HashMap<>();
            int idLike = 0;
            for (String value : values) {
                // namespaced only: these positions write "minecraft:flame"; a bare "1" or "north" is no file name
                if (value.indexOf(':') <= 0 || !Resolver.ID.matcher(value).matches()) {
                    continue;
                }
                idLike++;
                Set<String> found = folders.get(RegistryData.normalize(value));
                if (found == null) {
                    continue;
                }
                Set<String> templates = new LinkedHashSet<>();
                for (String folder : found) {
                    templates.add(folder);
                    templates.add(generalized(folder, keys));
                }
                templates.forEach(template -> votes.merge(template, 1, Integer::sum));
            }
            if (idLike == 0 || idLike * 2 < values.size()) {
                return null;
            }
            int needed = (idLike * 9 + 9) / 10;
            Reference qualified = qualified(values, needed);
            if (qualified != null) {
                return qualified;
            }
            // a template that names an enclosing key wins a tie: it holds for the map's other keys too
            String best = votes.entrySet().stream().filter(vote -> vote.getValue() >= needed)
                    .max(Comparator.<Map.Entry<String, Integer>>comparingInt(Map.Entry::getValue)
                            .thenComparing(vote -> vote.getKey().contains("{")))
                    .map(Map.Entry::getKey).orElse(null);
            return best == null ? null : new Reference(AssetKinds.PREFIX + best, false, false, false);
        }

        /**
         * Values written as whole paths below the namespace, extension included ({@code
         * "minecraft:textures/entity/copper_golem/copper_golem.png"}): the folder they share, whose ids keep it
         * ({@link AssetKinds#QUALIFIED}). Null when fewer than {@code needed} are such files.
         */
        private Reference qualified(Collection<String> values, int needed) {
            String common = null;
            int hits = 0;
            for (String value : values) {
                String id = RegistryData.normalize(value);
                if (!paths.contains(id)) {
                    continue;
                }
                hits++;
                String path = id.substring(id.indexOf(':') + 1);
                String folder = path.substring(0, Math.max(path.lastIndexOf('/'), 0));
                common = common == null ? folder : commonFolder(common, folder);
            }
            return hits < needed || common == null || common.isEmpty() ? null
                    : new Reference(AssetKinds.PREFIX + AssetKinds.QUALIFIED + common, false, false, false, true);
        }

        private static String commonFolder(String a, String b) {
            String[] x = a.split("/");
            String[] y = b.split("/");
            int n = 0;
            while (n < x.length && n < y.length && x[n].equals(y[n])) {
                n++;
            }
            return String.join("/", Arrays.copyOf(x, n));
        }

        /** {@code textures/entity/equipment/humanoid} with enclosing keys [texture, humanoid, layers] → {@code …/{1}}. */
        private static String generalized(String folder, List<String> keys) {
            String[] parts = folder.split("/");
            for (int i = 1; i < parts.length; i++) {
                int index = keys.indexOf(parts[i]);
                if (index >= 1) {
                    parts[i] = "{" + index + "}";
                }
            }
            return String.join("/", parts);
        }
    }

    private static Reference lenient(Reference reference) {
        return reference == null ? null
                : new Reference(reference.id(), reference.registry(), reference.tags(), false, reference.extension(),
                        reference.tagIds());
    }

    /** The client jar's top asset folders holding JSON files ({@code atlases}, {@code models}, {@code font} …). */
    private static List<String> jsonAssetFolders(DataPackContents assets) {
        Set<String> folders = new TreeSet<>();
        for (String folder : assets.folders()) {
            if (folder.indexOf('/') < 0 && !assets.ids(folder, ".json").isEmpty()) {
                folders.add(folder);
            }
        }
        return List.copyOf(folders);
    }

    /** Matches the strings of a position against every registry and data pack kind. */
    static final class Resolver {

        private static final Pattern ID = Pattern.compile("([a-z0-9_.-]+:)?[a-z0-9_./-]+");

        private record Source(String id, boolean registry, int size, String name, boolean extension) {
        }

        private final Map<String, List<Source>> elements = new HashMap<>();
        private final Map<String, List<Source>> tags = new HashMap<>();

        /** @param assets vanilla resource pack files (relative to {@code assets/}); each folder is a source of ids */
        Resolver(RegistryData registries, DataResources vanilla, DataPackContents assets) {
            for (String folder : assets.folders()) {
                List<String> ids = assets.ids(folder);
                index(elements, ids, source(AssetKinds.PREFIX + folder, false, ids.size()));
                // some positions write the file name, extension included: "file": "minecraft:font/ascii.png"
                List<String> files = assets.fileIds(folder);
                Source named = source(AssetKinds.PREFIX + folder, false, files.size(), true);
                index(elements, files, named);
            }
            for (Map.Entry<String, List<String>> registry : registries.registries().entrySet()) {
                Source source = source(registry.getKey(), true, registry.getValue().size());
                index(elements, registry.getValue(), source);
                index(tags, vanilla.tags(registry.getKey()), source);
            }
            for (DataPackLayout.Kind kind : vanilla.layout().kinds()) {
                if (registries.registries().containsKey(kind.id())) {
                    continue;
                }
                List<String> ids = vanilla.elements(kind.id());
                List<String> kindTags = vanilla.tags(kind.id());
                if (!ids.isEmpty() || !kindTags.isEmpty()) {
                    Source source = source(kind.id(), false, ids.size());
                    index(elements, ids, source);
                    index(tags, kindTags, source);
                }
            }
        }

        private static Source source(String id, boolean registry, int size) {
            return source(id, registry, size, false);
        }

        private static Source source(String id, boolean registry, int size, boolean extension) {
            String path = id.substring(id.indexOf(':') + 1);
            return new Source(id, registry, size, path.substring(path.lastIndexOf('/') + 1), extension);
        }

        private static void index(Map<String, List<Source>> index, List<String> ids, Source source) {
            for (String id : ids) {
                index.computeIfAbsent(id, k -> new ArrayList<>(1)).add(source);
            }
        }

        /**
         * The registry or kind (nearly) all of {@code values} belong to, or null.
         *
         * @param key       the key the values are written under, which breaks ties ({@code "item"} prefers items to blocks)
         * @param parentKey the key of the enclosing object, which also breaks ties ({@code textures})
         */
        Reference reference(String key, String parentKey, Collection<String> values) {
            Map<Source, Integer> scores = new HashMap<>();
            int idLike = 0;
            boolean sawTag = false;
            for (String value : values) {
                boolean tag = value.startsWith("#");
                String id = tag ? value.substring(1) : value;
                if (!ID.matcher(id).matches()) {
                    continue;
                }
                idLike++;
                sawTag |= tag;
                List<Source> found = (tag ? tags : elements).get(RegistryData.normalize(id));
                if (found != null) {
                    for (Source source : found) {
                        scores.merge(source, 1, Integer::sum);
                    }
                }
            }
            if (idLike == 0 || idLike * 2 < values.size() || scores.isEmpty()) {
                return null;
            }
            String singular = key.endsWith("s") ? key.substring(0, key.length() - 1) : key;
            Source best = scores.keySet().stream().max(Comparator
                    .<Source>comparingInt(scores::get)
                    .thenComparing(source -> source.name().equals(key) || source.name().equals(singular)
                            || source.name().equals(singular + "_type"))
                    .thenComparing(source -> !parentKey.isEmpty() && source.name().equals(parentKey))
                    // a data pack kind before same-named resource pack files (trim material "minecraft:copper" is also
                    // equipment/copper.json)
                    .thenComparing(source -> !source.id().startsWith(AssetKinds.PREFIX))
                    .thenComparing(Source::registry)
                    .thenComparingInt(Source::size)).orElseThrow();
            int score = scores.get(best);
            if (score * 10 < idLike * 9) {
                return null;
            }
            // Strict only when every vanilla string here is a known entry or tag: then an unknown one is a mistake.
            return new Reference(best.id(), best.registry(), sawTag, best.registry() && score == values.size(), best.extension());
        }
    }
}
