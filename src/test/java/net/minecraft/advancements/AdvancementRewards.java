/*
 * Test fixture: a stand-in with the same bytecode shape as the game or library class of the same name, so the readers
 * in com.asdrucorp.intellip.language.bytecode are tested without the server jar (no network in tests, ever).
 */
package net.minecraft.advancements;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.commands.CacheableFunction;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;

import java.util.List;
import java.util.Optional;

public record AdvancementRewards(int experience, List<ResourceKey<Object>> loot, List<ResourceKey<Object>> recipes,
                                 Optional<String> function) {

    public static final Codec<AdvancementRewards> CODEC = RecordCodecBuilder.create(i -> i.group(
            Codec.INT.optionalFieldOf("experience", 0).forGetter(AdvancementRewards::experience),
            ResourceKey.codec(Registries.LOOT_TABLE).listOf().optionalFieldOf("loot", List.of())
                    .forGetter(AdvancementRewards::loot),
            ResourceKey.codec(Registries.RECIPE).listOf().optionalFieldOf("recipes", List.of())
                    .forGetter(AdvancementRewards::recipes),
            CacheableFunction.CODEC.optionalFieldOf("function").forGetter(AdvancementRewards::function)));
}
