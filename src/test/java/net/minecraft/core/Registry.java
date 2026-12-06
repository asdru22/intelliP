/*
 * Test fixture: a stand-in with the same bytecode shape as the game or library class of the same name, so the readers
 * in com.asdrucorp.intellip.language.bytecode are tested without the server jar (no network in tests, ever).
 */
package net.minecraft.core;

import com.mojang.serialization.Codec;

public interface Registry<T> {

    static <T> T register(Registry<? super T> registry, String name, T value) {
        return value;
    }

    /** 26.4: bootstrap methods register into a {@link WritableRegistry}. */
    static <T> T register(WritableRegistry<? super T> registry, String name, T value) {
        return value;
    }

    default Codec<T> byNameCodec() {
        return new Codec<>() { };
    }
}
