/*
 * Test fixture: a stand-in with the same bytecode shape as the game or library class of the same name, so the readers
 * in com.asdrucorp.intellip.language.bytecode are tested without the server jar (no network in tests, ever).
 */
package net.minecraft.world.level.storage.loot.functions;

import com.mojang.serialization.Codec;

public final class LootItemFunctions {

    /** One function or a list of them; the game's files read only one. */
    public static final Codec<Object> DIRECT_CODEC = null;
}
