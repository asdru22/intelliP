/*
 * Test fixture: a stand-in with the same bytecode shape as the game or library class of the same name, so the readers
 * in com.asdrucorp.intellip.language.bytecode are tested without the server jar (no network in tests, ever).
 */
package net.minecraft.world.level.storage;

import com.mojang.serialization.Codec;
import net.minecraft.nbt.CompoundTag;

public class TagValueOutput implements ValueOutput {

    public static TagValueOutput createWithContext(Object reporter, Object lookup) {
        return new TagValueOutput();
    }

    @Override
    public <T> void store(String key, Codec<T> codec, T value) {
    }

    @Override
    public void putBoolean(String key, boolean value) {
    }

    @Override
    public void putInt(String key, int value) {
    }

    @Override
    public void putString(String key, String value) {
    }

    @Override
    public ValueOutput child(String key) {
        return this;
    }

    @Override
    public ValueOutputList childrenList(String key) {
        return null;
    }

    public CompoundTag buildResult() {
        return new CompoundTag();
    }
}
