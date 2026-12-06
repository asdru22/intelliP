/*
 * Test fixture: a stand-in with the same bytecode shape as the game or library class of the same name, so the readers
 * in com.asdrucorp.intellip.language.bytecode are tested without the server jar (no network in tests, ever).
 */
package net.minecraft.world.entity;

import com.mojang.serialization.Codec;
import net.minecraft.world.level.storage.ValueInput;

public interface Leashable {

    default void readLeashData(ValueInput input) {
        input.read("leash", Codec.INT);
    }
}
