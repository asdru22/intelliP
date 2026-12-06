/*
 * Test fixture: a stand-in with the same bytecode shape as the game or library class of the same name, so the readers
 * in com.asdrucorp.intellip.language.bytecode are tested without the server jar (no network in tests, ever).
 */
package net.minecraft.core.component;

import com.mojang.serialization.Codec;

public class DataComponentType<T> {

    public static <T> Builder<T> builder() {
        return new Builder<>();
    }

    public static class Builder<T> {

        public Builder<T> persistent(Codec<T> codec) {
            return this;
        }

        public Builder<T> networkSynchronized(Object streamCodec) {
            return this;
        }

        public Builder<T> cacheEncoding() {
            return this;
        }

        public DataComponentType<T> build() {
            return new DataComponentType<>();
        }
    }
}
