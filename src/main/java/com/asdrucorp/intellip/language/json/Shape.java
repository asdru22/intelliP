package com.asdrucorp.intellip.language.json;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * What the vanilla data pack writes at one position of one kind of file, for example "the {@code rolls} of a loot table
 * pool": which JSON types appear there, which keys an object has, what an array holds, which strings it uses and
 * whether those strings are entries of a registry. Shapes form a tree that mirrors the files; see {@link JsonSchema}.
 *
 * <p>Objects that name their own type ({@code "type": "minecraft:item"}, {@code "function": …}, {@code "trigger": …})
 * are split into {@linkplain #variants() variants}, one per type, so a loot entry of type {@code item} suggests
 * {@code name} and one of type {@code tag} does not.
 *
 * <p>Built by {@link JsonSchemaBuilder} or read by {@link JsonSchemaCodec}; read-only for everyone else.
 */
public final class Shape {

    public static final int OBJECT = 1;
    public static final int ARRAY = 2;
    public static final int STRING = 4;
    public static final int NUMBER = 8;
    public static final int BOOLEAN = 16;
    public static final int NULL = 32;

    /** Distinct strings kept per position; positions with more are open-ended (names, translation keys). */
    static final int MAX_STRINGS = 128;

    int count;
    int types;
    Set<String> strings;
    boolean manyStrings;
    Map<String, Shape> fields;
    Map<String, Shape> variants;
    Shape items;
    /** For maps (objects keyed by free names, like advancement criteria): the shape of every value. */
    Shape any;
    Reference reference;
    /** Learned from default values (the item components report) while building: never strict. Not saved. */
    boolean defaults;
    /**
     * For objects that name their type ({@code "type": …}) where the game's codec dispatches: the key and the registry of
     * the types, whose variants are in {@link JsonSchema#variant(String, String)}. Null otherwise.
     */
    String dispatchKey;
    String dispatchRegistry;
    /** For numbers: what the game's codec accepts here ({@code Codec.intRange(0, 255)}), or null. */
    NumberRange range;
    /** For strings: every name the game's codec accepts here (an enum's serialized names), or null when any string goes. */
    List<String> allowed;

    Shape() {
    }

    static Shape of(int types) {
        Shape shape = new Shape();
        shape.types = types;
        return shape;
    }

    /** How often vanilla wrote a value here. */
    public int count() {
        return count;
    }

    /** The JSON types seen here, as a bit set of {@link #OBJECT}, {@link #ARRAY}, {@link #STRING} … */
    public int types() {
        return types;
    }

    public boolean has(int type) {
        return (types & type) != 0;
    }

    /** The distinct strings seen here; only the first {@value #MAX_STRINGS} when {@link #manyStrings}. */
    public Set<String> strings() {
        return strings == null ? Set.of() : Collections.unmodifiableSet(strings);
    }

    /** Keys of objects without a variant, and their values. */
    public Map<String, Shape> fields() {
        return fields == null ? Map.of() : Collections.unmodifiableMap(fields);
    }

    /** Objects by their type: {@code "type=minecraft:item"} to the shape of loot entries of type item. */
    public Map<String, Shape> variants() {
        return variants == null ? Map.of() : Collections.unmodifiableMap(variants);
    }

    /** The elements of arrays, or null. */
    public Shape items() {
        return items;
    }

    /**
     * For objects whose keys are free names rather than fixed fields (advancement criteria …): the shape of any value;
     * such objects have no {@link #fields()}. Null otherwise.
     */
    public Shape any() {
        return any;
    }

    /** The key objects here name their type with, when the game's codec dispatches on it ({@code type}); else null. */
    public String dispatchKey() {
        return dispatchKey;
    }

    /** The registry of the types objects here name ({@code minecraft:loot_function_type}); else null. */
    public String dispatchRegistry() {
        return dispatchRegistry;
    }

    /** The numbers the game's codec accepts here, or null when unknown. */
    public NumberRange range() {
        return range;
    }

    /** Every string the game's codec accepts here (an enum's names), or an empty list when any string goes. */
    public List<String> allowed() {
        return allowed == null ? List.of() : allowed;
    }

    /** The registry or data pack resource the strings here name, or null. */
    public Reference reference() {
        return reference;
    }

    Shape field(String key) {
        if (fields == null) {
            fields = new TreeMap<>();
        }
        return fields.computeIfAbsent(key, k -> new Shape());
    }

    Shape variant(String key) {
        if (variants == null) {
            variants = new TreeMap<>();
        }
        return variants.computeIfAbsent(key, k -> new Shape());
    }

    Shape elements() {
        if (items == null) {
            items = new Shape();
        }
        return items;
    }

    Shape anyValue() {
        if (any == null) {
            any = new Shape();
        }
        return any;
    }

    /** Adds everything {@code other} saw to this shape. */
    void mergeFrom(Shape other) {
        count += other.count;
        types |= other.types;
        if (other.strings != null) {
            other.strings.forEach(this::addString);
        }
        manyStrings |= other.manyStrings;
        defaults |= other.defaults;
        if (range == null) {
            range = other.range;
        }
        if (allowed == null) {
            allowed = other.allowed;
        } else if (other.allowed != null && !allowed.equals(other.allowed)) {
            Set<String> both = new LinkedHashSet<>(allowed);
            both.addAll(other.allowed);
            allowed = List.copyOf(both);
        }
        if (reference == null) {
            // only asset folder templates exist this early (JsonSchemaBuilder.learnAssetFolders), the same for each
            // key of a collapsed map
            reference = other.reference;
        }
        if (dispatchRegistry == null) {
            dispatchKey = other.dispatchKey;
            dispatchRegistry = other.dispatchRegistry;
        }
        if (other.fields != null) {
            other.fields.forEach((key, field) -> field(key).mergeFrom(field));
        }
        if (other.variants != null) {
            other.variants.forEach((key, variant) -> variant(key).mergeFrom(variant));
        }
        if (other.items != null) {
            elements().mergeFrom(other.items);
        }
        if (other.any != null) {
            anyValue().mergeFrom(other.any);
        }
    }

    void addString(String value) {
        if (manyStrings) {
            return;
        }
        if (strings == null) {
            strings = new LinkedHashSet<>();
        }
        if (strings.size() < MAX_STRINGS) {
            strings.add(value);
        } else if (!strings.contains(value)) {
            // The first strings stay as a sample: enough to tell which registry the position names.
            manyStrings = true;
        }
    }

    /** {@code "object | string"}: the type names in a bit set of types. */
    public static String describe(int types) {
        List<String> names = new ArrayList<>();
        String[] all = {"object", "array", "string", "number", "boolean", "null"};
        for (int i = 0; i < all.length; i++) {
            if ((types & (1 << i)) != 0) {
                names.add(all[i]);
            }
        }
        return String.join(" | ", names);
    }
}
