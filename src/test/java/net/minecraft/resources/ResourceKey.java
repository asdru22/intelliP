/*
 * Test fixture: a stand-in with the same bytecode shape as the game or library class of the same name, so the readers
 * in com.asdrucorp.intellip.language.bytecode are tested without the server jar (no network in tests, ever).
 */
package net.minecraft.resources;

import com.mojang.serialization.Codec;

public final class ResourceKey<T> {

    public static <T> ResourceKey<T> createRegistryKey(String name) {
        return new ResourceKey<>();
    }

    public static <T> ResourceKey<T> create(ResourceKey<?> registry, Object id) {
        return new ResourceKey<>();
    }

    public static <T> Codec<ResourceKey<T>> codec(ResourceKey<T> registry) {
        return new Codec<>() { };
    }
}
