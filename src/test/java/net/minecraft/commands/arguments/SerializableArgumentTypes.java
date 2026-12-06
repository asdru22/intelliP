/*
 * Test fixture: a stand-in with the same bytecode shape as the game or library class of the same name, so the readers
 * in com.asdrucorp.intellip.language.bytecode are tested without the server jar (no network in tests, ever).
 */
package net.minecraft.commands.arguments;

import net.minecraft.core.Registry;
import net.minecraft.core.WritableRegistry;

/** 26.4: the parsers' registrations (ArgumentTypeInfos before). */
public class SerializableArgumentTypes {

    public static void bootstrap(WritableRegistry<Object> registry) {
        Registry.register(registry, "heightmap", HeightmapArgument.TYPE);
        Registry.register(registry, "context_int_provider", ContextIntProviderArgument.TYPE);
    }
}
