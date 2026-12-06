/*
 * Test fixture: a stand-in with the same bytecode shape as the game or library class of the same name, so the readers
 * in com.asdrucorp.intellip.language.bytecode are tested without the server jar (no network in tests, ever).
 */
package com.mojang.serialization;

import com.mojang.serialization.codecs.RecordCodecBuilder;

import java.util.function.Function;

public class MapCodec<A> {

    public static <A> MapCodec<A> recursive(String name, Function<Codec<A>, MapCodec<A>> wrapped) {
        return new MapCodec<>();
    }

    public static <A> MapCodec<A> unit(A value) {
        return new MapCodec<>();
    }

    public <O> RecordCodecBuilder<O, A> forGetter(Function<O, A> getter) {
        return new RecordCodecBuilder<>();
    }

    public Codec<A> codec() {
        return new Codec<>() { };
    }

    public <S> MapCodec<S> xmap(Function<? super A, ? extends S> to, Function<? super S, ? extends A> from) {
        return new MapCodec<>();
    }
}
