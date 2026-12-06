/*
 * Test fixture: a stand-in with the same bytecode shape as the game or library class of the same name, so the readers
 * in com.asdrucorp.intellip.language.bytecode are tested without the server jar (no network in tests, ever).
 */
package net.minecraft.world.provider;

import net.minecraft.core.Registry;
import net.minecraft.core.WritableRegistry;

/** 26.4 shape: the bootstrap takes a WritableRegistry. */
public final class IntProviderTypes {

    public static void bootstrap(WritableRegistry<Object> registry) {
        Registry.register(registry, "constant", Constant.CODEC);
    }
}
