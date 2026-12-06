/*
 * Test fixture: a stand-in with the same bytecode shape as the game or library class of the same name, so the readers
 * in com.asdrucorp.intellip.language.bytecode are tested without the server jar (no network in tests, ever).
 */
package net.minecraft.world.effect;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import java.util.Optional;

/** Like the game's {@code MobEffectInstance.Details}: an effect may hide another effect. */
public record MobEffectInstance(int amplifier, Optional<MobEffectInstance> hiddenEffect) {

    public static final MapCodec<MobEffectInstance> MAP_CODEC = MapCodec.recursive("MobEffectInstance",
            codec -> RecordCodecBuilder.mapCodec(i -> i.group(
                    Codec.INT.optionalFieldOf("amplifier", 0).forGetter(MobEffectInstance::amplifier),
                    codec.optionalFieldOf("hidden_effect").forGetter(MobEffectInstance::hiddenEffect))));
}
