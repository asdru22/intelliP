/*
 * Test fixture: a stand-in with the same bytecode shape as the game or library class of the same name, so the readers
 * in com.asdrucorp.intellip.language.bytecode are tested without the server jar (no network in tests, ever).
 */
package net.minecraft.advancements;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import java.util.Map;
import java.util.Optional;

public record Advancement(Optional<AdvancementRewards> rewards, Map<String, String> criteria,
                          boolean sendsTelemetryEvent) {

    public static final Codec<Advancement> CODEC = RecordCodecBuilder.create(i -> i.group(
            AdvancementRewards.CODEC.optionalFieldOf("rewards").forGetter(Advancement::rewards),
            Codec.unboundedMap(Codec.STRING, Codec.STRING).fieldOf("criteria").forGetter(Advancement::criteria),
            Codec.BOOL.optionalFieldOf("sends_telemetry_event", false).forGetter(Advancement::sendsTelemetryEvent)));
}
