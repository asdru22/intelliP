package com.asdrucorp.intellip.language.nbt;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/**
 * What a position of an entity's or block entity's NBT holds, as the game's code reads it
 * ({@link com.asdrucorp.intellip.language.bytecode.GameNbt}): a compound with named keys, a list, a number of some width,
 * a string, a text component, an id of a registry, or anything.
 *
 * <p>{@link Compound}s form a graph (codecs are recursive, a passenger is an entity again), so walking it must be
 * depth-limited. Compounds are filled in while the game's code is read and are read-only afterwards.
 */
public sealed interface NbtType {

    NbtType ANY = new Any();
    NbtType TEXT = new Text();

    /** What a scalar is: a number of a given width, a boolean (a byte), a string or a typed array. */
    enum Kind {
        BOOLEAN, BYTE, SHORT, INT, LONG, FLOAT, DOUBLE, NUMBER, STRING, BYTE_ARRAY, INT_ARRAY, LONG_ARRAY;

        public String label() {
            return switch (this) {
                case BYTE_ARRAY -> "byte array";
                case INT_ARRAY -> "int array";
                case LONG_ARRAY -> "long array";
                default -> name().toLowerCase(Locale.ROOT);
            };
        }

        public boolean numeric() {
            return ordinal() <= NUMBER.ordinal();
        }

    }

    /** What a position holds, in a few words ({@code byte}, {@code list of compound}, {@code minecraft:item id}). */
    String describe();

    /** Anything: the game reads it in a way the IDE could not follow. */
    record Any() implements NbtType {
        @Override
        public String describe() {
            return "any";
        }
    }

    /** A text component ({@code ComponentSerialization.CODEC}). */
    record Text() implements NbtType {
        @Override
        public String describe() {
            return "text component";
        }
    }

    /**
     * A number, boolean, string or typed array.
     *
     * @param strict whether the game reads exactly this ({@code input.getIntOr}): another kind of value is ignored by
     *               the game and worth a warning. Values read through a codec are not strict, as codecs often take
     *               other forms too.
     */
    record Scalar(Kind kind, boolean strict) implements NbtType {
        @Override
        public String describe() {
            return kind.label();
        }
    }

    /** An id of {@code registry} ({@code minecraft:item}) or of a data pack kind. */
    record Ref(String registry) implements NbtType {
        @Override
        public String describe() {
            return registry + " id";
        }
    }

    /**
     * Any of several forms, as a codec that takes either reads them ({@code leash}: a UUID compound or a position;
     * a block state: an id or {@code {id, properties}}). Never strict: a value no form fits is left alone.
     */
    record OneOf(java.util.List<NbtType> forms) implements NbtType {

        public OneOf {
            forms = java.util.List.copyOf(forms);
        }

        @Override
        public String describe() {
            return String.join(" | ", forms.stream().map(NbtType::describe).distinct().toList());
        }
    }

    /** The compound (or map) form of {@code type}: itself, or the first such form of a {@link OneOf}; else null. */
    static NbtType compoundForm(NbtType type) {
        if (type instanceof OneOf(java.util.List<NbtType> forms)) {
            for (NbtType form : forms) {
                if (form instanceof Compound || form instanceof MapOf) {
                    return form;
                }
            }
            return null;
        }
        return type;
    }

    /** The list form of {@code type}: itself, or the first list form of a {@link OneOf}; else null. */
    static ListOf listForm(NbtType type) {
        if (type instanceof ListOf list) {
            return list;
        }
        if (type instanceof OneOf(java.util.List<NbtType> forms)) {
            for (NbtType form : forms) {
                if (form instanceof ListOf list) {
                    return list;
                }
            }
        }
        return null;
    }

    /** A list; {@code strict} as for {@link Scalar}. */
    record ListOf(NbtType element, boolean strict) implements NbtType {
        @Override
        public String describe() {
            return element instanceof Compound ? "list of compound" : "list";
        }
    }

    /** A compound keyed by free names, each value of the same type. */
    record MapOf(NbtType value) implements NbtType {
        @Override
        public String describe() {
            return "compound";
        }
    }

    /** What a compound that holds a whole entity or block entity is keyed by: its {@code id}. */
    enum Dispatch {
        ENTITY, BLOCK_ENTITY
    }

    /**
     * A compound with named keys. Identity matters (it may be shared and recursive), so equality is identity.
     */
    final class Compound implements NbtType {

        private final Map<String, NbtType> fields = new LinkedHashMap<>();
        private final Set<String> writeOnly = new LinkedHashSet<>();
        private boolean complete;
        private boolean writeComplete = true;
        private final boolean strict;
        private Dispatch dispatch;

        /**
         * @param complete whether every key the game reads is known, so an unknown key is worth a warning
         * @param strict   whether the game reads exactly a compound here, so another kind of value is worth a warning
         */
        public Compound(boolean complete, boolean strict) {
            this.complete = complete;
            this.strict = strict;
        }

        public Map<String, NbtType> fields() {
            return fields;
        }

        public NbtType field(String key) {
            return fields.get(key);
        }

        /** Adds {@code key} unless it is known already; returns what the key holds. */
        public NbtType put(String key, NbtType type) {
            NbtType old = fields.putIfAbsent(key, type);
            if (old instanceof Any && !(type instanceof Any)) {
                fields.put(key, type);
                return type;
            }
            return old == null ? type : old;
        }

        public boolean complete() {
            return complete;
        }

        /** Some key could not be read: unknown keys are no longer worth a warning. */
        public void incomplete() {
            complete = false;
        }

        /**
         * Whether every key the game saves here is known too (what {@code data get} sees); an unknown key of an NBT path
         * is only worth a warning when this and {@link #complete()} hold.
         */
        public boolean writeComplete() {
            return writeComplete;
        }

        /** Some saved key could not be read. */
        public void writeIncomplete() {
            writeComplete = false;
        }

        /** The keys the game saves here but never reads: they show in {@code data get}, setting them does nothing. */
        public Set<String> writeOnly() {
            return writeOnly;
        }

        public boolean isWriteOnly(String key) {
            return writeOnly.contains(key);
        }

        /** Adds a key the game only saves, unless it is known already. */
        public void putWritten(String key, NbtType type) {
            if (!fields.containsKey(key)) {
                fields.put(key, type);
                writeOnly.add(key);
            }
        }

        public boolean strict() {
            return strict;
        }

        /** Non-null when this compound is a whole entity or block entity, whose keys depend on its {@code id}. */
        public Dispatch dispatch() {
            return dispatch;
        }

        public void dispatch(Dispatch dispatch) {
            this.dispatch = dispatch;
        }

        /** Copies every key of {@code other} that this compound lacks. */
        public void addAll(Compound other) {
            other.fields.forEach((key, type) -> {
                if (!fields.containsKey(key) && other.isWriteOnly(key)) {
                    putWritten(key, type);
                } else {
                    put(key, type);
                }
            });
            if (!other.complete) {
                complete = false;
            }
            if (!other.writeComplete) {
                writeComplete = false;
            }
        }

        @Override
        public String describe() {
            return "compound";
        }

        @Override
        public String toString() {
            return "Compound" + fields.keySet() + (complete ? "" : " (incomplete)");
        }
    }
}
