/*
 * Test fixture: a stand-in with the same bytecode shape as the game or library class of the same name, so the readers
 * in com.asdrucorp.intellip.language.bytecode are tested without the server jar (no network in tests, ever).
 */
package net.minecraft.world.entity;

import com.mojang.serialization.Codec;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Rarity;

import java.util.Map;

/** Like the game's: items keyed by the names of an enum (the game's is {@code EquipmentSlot}). */
public final class EntityEquipment {

    public static final Codec<Map<Rarity, ItemStack>> CODEC = Codec.unboundedMap(Rarity.CODEC, ItemStack.CODEC)
            .xmap(map -> map, map -> map);
}
