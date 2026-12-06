/*
 * Test fixture: a stand-in with the same bytecode shape as the game or library class of the same name, so the readers
 * in com.asdrucorp.intellip.language.bytecode are tested without the server jar (no network in tests, ever).
 */
package net.minecraft.core;

import com.mojang.serialization.Codec;

import java.util.stream.IntStream;

public class Vec3i {

    public static final Codec<Vec3i> CODEC = Codec.INT_STREAM.comapFlatMap(stream -> null, pos -> IntStream.of(0, 0, 0));
}
