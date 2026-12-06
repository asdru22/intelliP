/*
 * Test fixture: a stand-in with the same bytecode shape as the game or library class of the same name, so the readers
 * in com.asdrucorp.intellip.language.bytecode are tested without the server jar (no network in tests, ever).
 */
package com.mojang.serialization.codecs;

import com.mojang.serialization.Codec;

import java.util.function.Function;

public final class RecordCodecBuilder<O, F> {

    public static <O> Codec<O> create(Function<Instance<O>, Object> builder) {
        return new Codec<>() { };
    }

    public static <O> com.mojang.serialization.MapCodec<O> mapCodec(Function<Instance<O>, Object> builder) {
        return new com.mojang.serialization.MapCodec<>();
    }

    public static final class Instance<O> {

        public Object group(Object... fields) {
            return fields;
        }
    }
}
