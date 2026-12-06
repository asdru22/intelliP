package com.asdrucorp.intellip.language.bytecode;

import java.util.ArrayList;
import java.util.List;

/**
 * A symbolic value on the operand stack of a method, as {@link Interpreter} sees it: not what the value is at run time,
 * but the expression that produced it ({@code ResourceKey.codec(Registries.LOOT_TABLE).listOf()}). That is enough to
 * read what the game's code declares: codec fields, registry keys, enum constants, argument type registrations.
 */
public sealed interface Value {

    /** A value nothing is known about (arithmetic, instance fields, merged control flow …). */
    Value UNKNOWN = new Unknown();

    record Unknown() implements Value {
    }

    /** A constant: {@code String}, {@code Integer}, {@code Long}, {@code Float}, {@code Double} or {@link ClassRef}. */
    record Const(Object value) implements Value {
    }

    /** A class literal ({@code SlotsArgument.class}), by internal name. */
    record ClassRef(String internalName) {
    }

    /** The {@code index}-th parameter of the method being read ({@code this} is 0 for instance methods). */
    record Param(int index) implements Value {
    }

    /** {@code getstatic owner.name}. */
    record Static(String owner, String name, String descriptor) implements Value {
    }

    /** {@code getfield receiver.name}, a field of {@code owner}. */
    record Field(Value receiver, String owner, String name) implements Value {
    }

    /** A method call; {@code receiver} is null for static calls. */
    record Call(String owner, String name, String descriptor, Value receiver, List<Value> args) implements Value {

        /** The internal name of the returned class, or the raw descriptor for primitives and arrays. */
        public String returnType() {
            String ret = descriptor.substring(descriptor.indexOf(')') + 1);
            return ret.startsWith("L") ? ret.substring(1, ret.length() - 1) : ret;
        }
    }

    /** {@code new owner(args)}; the arguments are filled in when the constructor call is read. */
    record New(String owner, List<Value> args) implements Value {

        New(String owner) {
            this(owner, new ArrayList<>());
        }

        @Override
        public boolean equals(Object other) {
            return this == other;
        }

        @Override
        public int hashCode() {
            return System.identityHashCode(this);
        }
    }

    /** A lambda or method reference to {@code owner.name}, with the values it captured. */
    record Lambda(String owner, String name, String descriptor, List<Value> captured) implements Value {
    }

    /** An element read from an array ({@code values[i]} in a loop over an enum's constants). */
    record Element(Value array) implements Value {
    }

    /** An array built in place ({@code new String[]{"a", "b"}}); unknown elements stay {@link #UNKNOWN}. */
    record Array(List<Value> elements) implements Value {

        @Override
        public boolean equals(Object other) {
            return this == other;
        }

        @Override
        public int hashCode() {
            return System.identityHashCode(this);
        }
    }

    /** The string constant this value is, or null. */
    static String string(Value value) {
        return value instanceof Const(String s) ? s : null;
    }

    /** The int constant this value is, or null. */
    static Integer integer(Value value) {
        return value instanceof Const(Integer i) ? i : null;
    }
}
