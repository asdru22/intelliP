/*
 * Test fixture: a stand-in with the same bytecode shape as the game or library class of the same name, so the readers
 * in com.asdrucorp.intellip.language.bytecode are tested without the server jar (no network in tests, ever).
 */
package com.mojang.serialization;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.IntStream;

public interface Codec<A> {

    Codec<Integer> INT = new Codec<>() { };
    Codec<String> STRING = new Codec<>() { };
    Codec<Boolean> BOOL = new Codec<>() { };
    Codec<Float> FLOAT = new Codec<>() { };
    Codec<Long> LONG = new Codec<>() { };
    Codec<IntStream> INT_STREAM = new Codec<>() { };

    static Codec<String> string(int minLength, int maxLength) {
        return STRING;
    }

    default <S> Codec<S> comapFlatMap(Function<? super A, ? extends DataResult<? extends S>> to,
                                      Function<? super S, ? extends A> from) {
        return new Codec<>() { };
    }

    static Codec<Integer> intRange(int min, int max) {
        return INT;
    }

    static Codec<Float> floatRange(float min, float max) {
        return FLOAT;
    }

    default Codec<A> validate(Function<A, DataResult<A>> check) {
        return this;
    }

    default MapCodec<A> fieldOf(String name) {
        return new MapCodec<>();
    }

    default MapCodec<Optional<A>> optionalFieldOf(String name) {
        return new MapCodec<>();
    }

    default MapCodec<A> optionalFieldOf(String name, A defaultValue) {
        return new MapCodec<>();
    }

    default <E> Codec<E> dispatch(String key, Function<E, A> type, Function<A, MapCodec<? extends E>> codec) {
        return new Codec<>() { };
    }

    default MapCodec<Optional<A>> lenientOptionalFieldOf(String name) {
        return new MapCodec<>();
    }

    default <E> MapCodec<E> dispatchMap(String key, Function<E, A> type, Function<A, ? extends MapCodec<? extends E>> codec) {
        return new MapCodec<>();
    }

    default <E> Codec<E> dispatch(Function<E, A> type, Function<A, Object> codec) {
        return new Codec<>() { };
    }

    default Object parse(Object ops, Object input) {
        return null;
    }

    default Codec<List<A>> listOf() {
        return new Codec<>() { };
    }

    static <K, V> Codec<Map<K, V>> unboundedMap(Codec<K> key, Codec<V> value) {
        return new Codec<>() { };
    }

    static <A> Codec<A> lazyInitialized(Supplier<Codec<A>> delegate) {
        return new Codec<>() { };
    }

    static <A> MapCodec<Optional<A>> optionalField(String name, Codec<A> elementCodec, boolean lenient) {
        return new MapCodec<>();
    }

    static <K, V> Codec<Map<K, V>> dispatchedMap(Codec<K> keyCodec, Function<K, Codec<? extends V>> valueCodec) {
        return new Codec<>() { };
    }

    default <S> Codec<S> xmap(Function<? super A, ? extends S> to, Function<? super S, ? extends A> from) {
        return new Codec<>() { };
    }
}
