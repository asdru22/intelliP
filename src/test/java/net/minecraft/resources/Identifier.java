/*
 * Test fixture: a stand-in with the same bytecode shape as the game or library class of the same name, so the readers
 * in com.asdrucorp.intellip.language.bytecode are tested without the server jar (no network in tests, ever).
 */
package net.minecraft.resources;

import com.mojang.serialization.Codec;

public final class Identifier {

    public static final Codec<Identifier> CODEC = new Codec<>() { };

    public static Identifier withDefaultNamespace(String path) {
        return new Identifier();
    }
}
