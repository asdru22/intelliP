/*
 * Test fixture: a stand-in with the same bytecode shape as the game or library class of the same name, so the readers
 * in com.asdrucorp.intellip.language.bytecode are tested without the server jar (no network in tests, ever).
 */
package net.minecraft.world.item;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.util.ExtraCodecs;

import java.util.Map;

/**
 * Like the game's: a recursive map codec, the codec made from it lazily ({@code Codec.lazyInitialized(MAP_CODEC::codec)}),
 * a count read through {@code ExtraCodecs.optionalAlwaysPresentFieldOf} and components keyed by parsed strings.
 */
public record ItemStack(String id, int count, Map<String, Integer> components) {

    public static final Codec<Map<String, Integer>> PATCH_CODEC = Codec.dispatchedMap(Codec.STRING, key -> Codec.INT);

    public static final MapCodec<ItemStack> MAP_CODEC = MapCodec.recursive("ItemStack",
            codec -> RecordCodecBuilder.mapCodec(i -> i.group(
                    Codec.STRING.fieldOf("id").forGetter(ItemStack::id),
                    ExtraCodecs.optionalAlwaysPresentFieldOf(ExtraCodecs.intRange(1, 99), "count", 1)
                            .forGetter(ItemStack::count),
                    PATCH_CODEC.optionalFieldOf("components", Map.of()).forGetter(ItemStack::components))));

    public static final Codec<ItemStack> CODEC = Codec.lazyInitialized(MAP_CODEC::codec);
}
