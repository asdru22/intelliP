/*
 * Test fixture: a stand-in with the same bytecode shape as the game or library class of the same name, so the readers
 * in com.asdrucorp.intellip.language.bytecode are tested without the server jar (no network in tests, ever).
 */
package net.minecraft.world.level.storage;

import com.mojang.serialization.Codec;

import java.util.Optional;

public interface ValueInput {

    <T> Optional<T> read(String key, Codec<T> codec);

    Optional<ValueInput> child(String key);

    ValueInput childOrEmpty(String key);

    ValueInputList childrenListOrEmpty(String key);

    <T> TypedInputList<T> listOrEmpty(String key, Codec<T> codec);

    boolean getBooleanOr(String key, boolean fallback);

    int getIntOr(String key, int fallback);

    float getFloatOr(String key, float fallback);

    Optional<String> getString(String key);

    interface ValueInputList extends Iterable<ValueInput> {
    }

    interface TypedInputList<T> extends Iterable<T> {
    }
}
