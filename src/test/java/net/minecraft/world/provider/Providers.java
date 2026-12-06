/*
 * Test fixture: a stand-in with the same bytecode shape as the game or library class of the same name, so the readers
 * in com.asdrucorp.intellip.language.bytecode are tested without the server jar (no network in tests, ever).
 */
package net.minecraft.world.provider;

import com.mojang.serialization.Codec;
import net.minecraft.core.registries.BuiltInRegistries;

public final class Providers {

    public static final Codec<Object> CODEC = BuiltInRegistries.PROVIDER_TYPE.byNameCodec()
            .dispatch(provider -> null, type -> null);
}
