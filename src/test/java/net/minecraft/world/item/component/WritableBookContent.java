/*
 * Test fixture: a stand-in with the same bytecode shape as the game or library class of the same name, so the readers
 * in com.asdrucorp.intellip.language.bytecode are tested without the server jar (no network in tests, ever).
 */
package net.minecraft.world.item.component;

import com.mojang.serialization.Codec;

public final class WritableBookContent {

    public static final Codec<String> PAGE_CODEC = Codec.string(0, 1024);
}
