/*
 * Test fixture: a stand-in with the same bytecode shape as the game or library class of the same name, so the readers
 * in com.asdrucorp.intellip.language.bytecode are tested without the server jar (no network in tests, ever).
 */
package net.minecraft.world.provider;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import java.util.List;

public record Add(List<Object> inputs) {

    public static final Codec<Add> CODEC = RecordCodecBuilder.create(i -> i.group(
            Providers.CODEC.listOf().fieldOf("inputs").forGetter(Add::inputs)));
}
