/*
 * Test fixture: a stand-in with the same bytecode shape as the game or library class of the same name, so the readers
 * in com.asdrucorp.intellip.language.bytecode are tested without the server jar (no network in tests, ever).
 */
package net.minecraft.world.level.storage;

import com.mojang.serialization.Codec;

public interface ValueOutput {

    <T> void store(String key, Codec<T> codec, T value);

    void putBoolean(String key, boolean value);

    void putInt(String key, int value);

    void putString(String key, String value);

    ValueOutput child(String key);

    ValueOutputList childrenList(String key);

    interface ValueOutputList {

        ValueOutput addChild();
    }
}
