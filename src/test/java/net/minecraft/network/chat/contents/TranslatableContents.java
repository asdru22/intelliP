/*
 * Test fixture: a stand-in with the same bytecode shape as the game or library class of the same name, so the readers
 * in com.asdrucorp.intellip.language.bytecode are tested without the server jar (no network in tests, ever).
 */
package net.minecraft.network.chat.contents;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.network.chat.ComponentSerialization;

public final class TranslatableContents {

    public static final MapCodec<TranslatableContents> MAP_CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
            Codec.STRING.fieldOf("translate").forGetter(contents -> null),
            Codec.STRING.lenientOptionalFieldOf("fallback").forGetter(contents -> null),
            ComponentSerialization.CODEC.listOf().optionalFieldOf("with").forGetter(contents -> null)));
}
