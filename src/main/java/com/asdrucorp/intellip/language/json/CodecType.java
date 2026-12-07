package com.asdrucorp.intellip.language.json;

import com.asdrucorp.intellip.language.Typos;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * What one of the game's codecs reads, as far as JSON support cares: an object with named fields, a list, a map, a
 * reference to a registry or data pack kind, or a plain value. Read from the server jar's code
 * ({@link com.asdrucorp.intellip.language.bytecode.GameCodecs}) and used by {@link JsonSchemaBuilder} to fill in what the
 * vanilla files never show: fields vanilla leaves out ({@code rewards.function} of an advancement) and the kind a string
 * names where vanilla wrote none.
 *
 * <p>{@link Record}s form a graph (codecs are recursive), so walking it must be depth-limited.
 */
public sealed interface CodecType {

    CodecType UNKNOWN = new Unknown();
    /** A text component ({@code ComponentSerialization.CODEC}): a string, a list of components or an object. */
    CodecType TEXT = new Text();
    /**
     * The variant table of the kinds of text component content, as schemas name it (an id mapper table, like the
     * client's); the tables of its event fields are below it ({@code mapper:text_component/click_event}).
     */
    String TEXT_TABLE = "mapper:text_component";

    record Unknown() implements CodecType {
    }

    /** A text component wherever the game's code reads one; its fields come from {@code GameComponents}. */
    record Text() implements CodecType {
    }

    /**
     * A plain value.
     *
     * @param types      a bit set of {@link Shape#STRING}, {@link Shape#NUMBER}, {@link Shape#BOOLEAN}
     * @param identifier whether the value is a namespaced id with no registry behind it ({@code Identifier.CODEC})
     * @param range      for numbers, which ones the codec accepts ({@code Codec.intRange(0, 255)}); null when unknown
     * @param values     for strings, every name the codec accepts ({@code StringRepresentable.fromEnum(Rarity::values)});
     *                   empty when any string goes
     */
    record Plain(int types, boolean identifier, NumberRange range, List<String> values, boolean open) implements CodecType {

        public Plain {
            values = values == null ? List.of() : List.copyOf(values);
        }

        public Plain(int types, boolean identifier, NumberRange range, List<String> values) {
            this(types, identifier, range, values, false);
        }

        /**
         * Names a string codec's parser knows ({@code TextColor}'s {@code red}, {@code gold} …) while it reads other
         * strings too ({@code #RRGGBB}): offered, never required.
         */
        public static Plain suggesting(List<String> values) {
            return new Plain(Shape.STRING, false, null, values, true);
        }

        public Plain(int types, boolean identifier) {
            this(types, identifier, null, List.of());
        }

        public static Plain number(NumberRange range) {
            return new Plain(Shape.NUMBER, false, range, List.of());
        }

        public static Plain names(List<String> values) {
            return new Plain(Shape.STRING, false, null, values);
        }
    }

    /**
     * An id of a registry or data pack kind ({@code minecraft:item}, {@code minecraft:loot_table}, {@code function}).
     *
     * @param tags   whether {@code #tag} is accepted
     * @param tagIds whether only tags are named, written without {@code #} ({@code TagKey.codec}: {@code "minecraft:doors"})
     */
    record Ref(String kind, boolean tags, boolean tagIds) implements CodecType {

        public Ref(String kind, boolean tags) {
            this(kind, tags, false);
        }
    }

    record ListOf(CodecType element) implements CodecType {
    }

    /** An object keyed by free names ({@code Codec.unboundedMap}). */
    record MapOf(CodecType value) implements CodecType {
    }

    /**
     * An object keyed by the entries of a registry ({@code Codec.dispatchedMap(registry.byNameCodec(), …)}: an entity
     * predicate is keyed by entity sub predicate types, a data component patch by component types), each entry's value
     * read by that entry's own codec, or by {@code values} when the value function hands back one codec whatever the
     * key ({@code debug_stick_state}: block → property name); null otherwise.
     */
    record KeyedMap(Ref keys, CodecType values) implements CodecType {

        public KeyedMap(Ref keys) {
            this(keys, null);
        }
    }

    /** Any of several forms ({@code Codec.either}, a registry entry or its inline value …). */
    record Union(List<CodecType> members) implements CodecType {
    }

    /** An object whose {@code key} names its type, each type with fields of its own; the types are an id of {@code type}. */
    record Dispatch(String key, CodecType type) implements CodecType {
    }

    /**
     * Fields of several kinds, exactly one of which an object has ({@code ComponentSerialization.createLegacyComponentMatcher}:
     * the kind is named by {@code key} or recognized by its fields). Inside a record its fields are all optional.
     */
    record Variants(String key, Map<String, CodecType> variants) implements CodecType {
    }

    /**
     * An object with fixed fields ({@code RecordCodecBuilder}). Fields are filled in after creation, so recursive codecs
     * can point at themselves.
     *
     * @param name     where it was read from ({@code net/minecraft/advancements/AdvancementRewards.lambda$static$0}), for logs
     * @param optional the fields that may be left out ({@code optionalFieldOf}); the others ({@code fieldOf}) are required
     * @param inlined  dispatches inlined into the record ({@code SelectItemModel}'s
     *                 {@code PROPERTIES.dispatchMap("property", …)}): their key is also a field, and the type named there
     *                 adds the fields of its own codec, so the object is a variant of the table by that key too
     */
    record Record(String name, Map<String, CodecType> fields, Set<String> optional, Map<String, CodecType> inlined)
            implements CodecType {

        public Record(String name) {
            this(name, new LinkedHashMap<>(), new LinkedHashSet<>(), new LinkedHashMap<>());
        }

        public Record(String name, Map<String, CodecType> fields) {
            this(name, fields, new LinkedHashSet<>(), new LinkedHashMap<>());
        }

        public Record(String name, Map<String, CodecType> fields, Set<String> optional) {
            this(name, fields, optional, new LinkedHashMap<>());
        }

        /** The fields that must be there. */
        public List<String> required() {
            return fields.keySet().stream().filter(field -> !optional.contains(field)).toList();
        }

        @Override
        public boolean equals(Object other) {
            return this == other;
        }

        @Override
        public int hashCode() {
            return System.identityHashCode(this);
        }

        @Override
        public String toString() {
            return "Record[" + name + " " + fields.keySet() + "]";
        }
    }

    /** The numbers a codec reads: one range shared by every form that reads a number, else null. */
    static NumberRange rangeOf(CodecType codec) {
        List<CodecType> forms = codec instanceof CodecType.Union(List<CodecType> members) ? members : List.of(codec);
        NumberRange found = null;
        for (CodecType form : forms) {
            if (form instanceof CodecType.Plain plain && (plain.types() & Shape.NUMBER) != 0) {
                if (plain.range() == null || (found != null && !found.equals(plain.range()))) {
                    return null;
                }
                found = plain.range();
            }
        }
        return found;
    }

    /**
     * The only strings a codec reads: the names of every form that reads a string, when each of them is an enum.
     * Null when some form takes any string or an id.
     */
    static List<String> namesOf(CodecType codec) {
        List<CodecType> forms = codec instanceof CodecType.Union(List<CodecType> members) ? members : List.of(codec);
        Set<String> found = new LinkedHashSet<>();
        for (CodecType form : forms) {
            switch (form) {
                case CodecType.Plain plain when (plain.types() & Shape.STRING) != 0 -> {
                    if (plain.values().isEmpty() || plain.open()) {
                        return null;
                    }
                    found.addAll(plain.values());
                }
                case CodecType.Plain _, CodecType.ListOf _, CodecType.MapOf _, CodecType.Record _,
                     CodecType.KeyedMap _, CodecType.Dispatch _, CodecType.Variants _ -> {
                }
                default -> {
                    // an id, a text component (a plain string is one) or something unread
                    return null;
                }
            }
        }
        return found.isEmpty() ? null : List.copyOf(found);
    }

    /** {@code Unknown value 'epik', expected one of common, uncommon, rare, epic; did you mean 'epic'?} */
    static String unknownName(String value, List<String> allowed) {
        StringBuilder message = new StringBuilder("Unknown value '").append(value).append("', expected ");
        message.append(allowed.size() == 1 ? "'" + allowed.getFirst() + "'"
                : allowed.size() <= 8 ? "one of " + String.join(", ", allowed) : "one of " + allowed.size() + " names");
        Typos.closest(value, allowed)
                .ifPresent(best -> message.append("; did you mean '").append(best).append("'?"));
        return message.toString();
    }

    /** {@code a | b}, flattening unions and dropping unknowns; {@link #UNKNOWN} when nothing is left. */
    static CodecType union(List<CodecType> types) {
        List<CodecType> members = new ArrayList<>();
        for (CodecType type : types) {
            if (type instanceof Union(List<CodecType> inner)) {
                inner.forEach(t -> {
                    if (!members.contains(t)) {
                        members.add(t);
                    }
                });
            } else if (!(type instanceof Unknown) && !members.contains(type)) {
                members.add(type);
            }
        }
        return members.isEmpty() ? UNKNOWN : members.size() == 1 ? members.getFirst() : new Union(List.copyOf(members));
    }
}
