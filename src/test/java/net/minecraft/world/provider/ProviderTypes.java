/*
 * Test fixture: a stand-in with the same bytecode shape as the game or library class of the same name, so the readers
 * in com.asdrucorp.intellip.language.bytecode are tested without the server jar (no network in tests, ever).
 */
package net.minecraft.world.provider;

import net.minecraft.core.Registry;

public final class ProviderTypes {

    public static Object bootstrap(Registry<Object> registry) {
        Registry.register(registry, "constant", Constant.CODEC);
        return register(registry, "add", Add.CODEC);
    }

    private static Object register(Registry<Object> registry, String name, Object codec) {
        return Registry.register(registry, name, codec);
    }
}
