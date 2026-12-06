/*
 * Test fixture: a stand-in with the same bytecode shape as the game or library class of the same name, so the readers
 * in com.asdrucorp.intellip.language.bytecode are tested without the server jar (no network in tests, ever).
 */
package net.minecraft.resources;

import com.mojang.serialization.Codec;
import net.minecraft.advancements.Advancement;
import net.minecraft.core.registries.Registries;

import java.util.List;

public final class RegistryDataLoader {

    public record RegistryData(ResourceKey<Object> key, Codec<?> codec) {
    }

    public static final List<RegistryData> DATA = List.of(new RegistryData(Registries.ADVANCEMENT, Advancement.CODEC));
}
