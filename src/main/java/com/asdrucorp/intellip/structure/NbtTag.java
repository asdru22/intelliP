package com.asdrucorp.intellip.structure;

import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * A value of Minecraft's binary NBT format (Java edition), as {@link NbtIo} reads it. Immutable: compounds keep their
 * keys in file order, arrays are copied in and out.
 */
public sealed interface NbtTag {

    byte END = 0;
    byte BYTE = 1;
    byte SHORT = 2;
    byte INT = 3;
    byte LONG = 4;
    byte FLOAT = 5;
    byte DOUBLE = 6;
    byte BYTE_ARRAY = 7;
    byte STRING = 8;
    byte LIST = 9;
    byte COMPOUND = 10;
    byte INT_ARRAY = 11;
    byte LONG_ARRAY = 12;

    /** The tag id written before the value ({@link #BYTE} … {@link #LONG_ARRAY}). */
    byte id();

    /** Name of a tag id as the game spells it in errors ({@code TAG_Compound}). */
    static String name(byte id) {
        return switch (id) {
            case END -> "TAG_End";
            case BYTE -> "TAG_Byte";
            case SHORT -> "TAG_Short";
            case INT -> "TAG_Int";
            case LONG -> "TAG_Long";
            case FLOAT -> "TAG_Float";
            case DOUBLE -> "TAG_Double";
            case BYTE_ARRAY -> "TAG_Byte_Array";
            case STRING -> "TAG_String";
            case LIST -> "TAG_List";
            case COMPOUND -> "TAG_Compound";
            case INT_ARRAY -> "TAG_Int_Array";
            case LONG_ARRAY -> "TAG_Long_Array";
            default -> "UNKNOWN_" + id;
        };
    }

    /** Byte, short, int, long, float or double. */
    sealed interface Numeric extends NbtTag {
        Number number();
    }

    record ByteTag(byte value) implements Numeric {
        public byte id() {
            return BYTE;
        }

        public Number number() {
            return value;
        }
    }

    record ShortTag(short value) implements Numeric {
        public byte id() {
            return SHORT;
        }

        public Number number() {
            return value;
        }
    }

    record IntTag(int value) implements Numeric {
        public byte id() {
            return INT;
        }

        public Number number() {
            return value;
        }
    }

    record LongTag(long value) implements Numeric {
        public byte id() {
            return LONG;
        }

        public Number number() {
            return value;
        }
    }

    record FloatTag(float value) implements Numeric {
        public byte id() {
            return FLOAT;
        }

        public Number number() {
            return value;
        }
    }

    record DoubleTag(double value) implements Numeric {
        public byte id() {
            return DOUBLE;
        }

        public Number number() {
            return value;
        }
    }

    record StringTag(String value) implements NbtTag {
        public byte id() {
            return STRING;
        }
    }

    record ByteArrayTag(byte[] value) implements NbtTag {
        public ByteArrayTag {
            value = value.clone();
        }

        public byte id() {
            return BYTE_ARRAY;
        }

        @Override
        public byte[] value() {
            return value.clone();
        }

        public int length() {
            return value.length;
        }

        @Override
        public boolean equals(Object o) {
            return o instanceof ByteArrayTag other && Arrays.equals(value, other.value);
        }

        @Override
        public int hashCode() {
            return Arrays.hashCode(value);
        }

        @Override
        public String toString() {
            return "ByteArrayTag" + Arrays.toString(value);
        }
    }

    record IntArrayTag(int[] value) implements NbtTag {
        public IntArrayTag {
            value = value.clone();
        }

        public byte id() {
            return INT_ARRAY;
        }

        @Override
        public int[] value() {
            return value.clone();
        }

        public int length() {
            return value.length;
        }

        @Override
        public boolean equals(Object o) {
            return o instanceof IntArrayTag other && Arrays.equals(value, other.value);
        }

        @Override
        public int hashCode() {
            return Arrays.hashCode(value);
        }

        @Override
        public String toString() {
            return "IntArrayTag" + Arrays.toString(value);
        }
    }

    record LongArrayTag(long[] value) implements NbtTag {
        public LongArrayTag {
            value = value.clone();
        }

        public byte id() {
            return LONG_ARRAY;
        }

        @Override
        public long[] value() {
            return value.clone();
        }

        public int length() {
            return value.length;
        }

        @Override
        public boolean equals(Object o) {
            return o instanceof LongArrayTag other && Arrays.equals(value, other.value);
        }

        @Override
        public int hashCode() {
            return Arrays.hashCode(value);
        }

        @Override
        public String toString() {
            return "LongArrayTag" + Arrays.toString(value);
        }
    }

    /**
     * A list; every element has tag id {@code elementType} ({@link #END} for an empty list written without a type).
     */
    record ListTag(byte elementType, List<NbtTag> elements) implements NbtTag {
        public ListTag {
            elements = List.copyOf(elements);
            for (NbtTag element : elements) {
                if (element.id() != elementType) {
                    throw new IllegalArgumentException(
                            name(element.id()) + " in a list of " + name(elementType));
                }
            }
        }

        public static ListTag of(List<? extends NbtTag> elements) {
            return new ListTag(elements.isEmpty() ? END : elements.getFirst().id(), List.copyOf(elements));
        }

        public byte id() {
            return LIST;
        }

        public int size() {
            return elements.size();
        }

        public NbtTag get(int index) {
            return elements.get(index);
        }
    }

    record CompoundTag(Map<String, NbtTag> entries) implements NbtTag {
        public static final CompoundTag EMPTY = new CompoundTag(Map.of());

        public CompoundTag {
            entries = Collections.unmodifiableMap(new LinkedHashMap<>(entries));
        }

        public byte id() {
            return COMPOUND;
        }

        public NbtTag get(String key) {
            return entries.get(key);
        }

        public boolean contains(String key) {
            return entries.containsKey(key);
        }

        /** The compound under {@code key}, or {@link #EMPTY} when absent or not a compound. */
        public CompoundTag compound(String key) {
            return entries.get(key) instanceof CompoundTag c ? c : EMPTY;
        }

        /** The list under {@code key}, or an empty list when absent or not a list. */
        public ListTag list(String key) {
            return entries.get(key) instanceof ListTag l ? l : new ListTag(END, List.of());
        }

        /** The string under {@code key}, or {@code fallback} when absent or not a string. */
        public String string(String key, String fallback) {
            return entries.get(key) instanceof StringTag(String value) ? value : fallback;
        }

        /** The number under {@code key} as int (any numeric tag, like the game's {@code getIntOr}), else fallback. */
        public int intValue(String key, int fallback) {
            return entries.get(key) instanceof Numeric n ? n.number().intValue() : fallback;
        }
    }
}
