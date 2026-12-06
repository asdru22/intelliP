/*
 * Test fixture: a stand-in with the same bytecode shape as the game or library class of the same name, so the readers
 * in com.asdrucorp.intellip.language.bytecode are tested without the server jar (no network in tests, ever).
 */
package net.minecraft.world.provider;

import com.mojang.serialization.Codec;
import java.util.Map;
import net.minecraft.core.registries.BuiltInRegistries;

/**
 * Keyed by a registry's entries, each value read by its entry's own codec (the game's component predicates of a
 * lock: {@code Codec.dispatchedMap(DATA_COMPONENT_PREDICATE_TYPE.byNameCodec(), Type::codec)}).
 */
public final class ProviderMap {

    public static final Codec<Map<Object, Object>> CODEC = Codec.dispatchedMap(
            BuiltInRegistries.PROVIDER_TYPE.byNameCodec(), ProviderMap::codecOf);

    private static Codec<Object> codecOf(Object type) {
        return null;
    }
}
