/*
 * Test fixture: a stand-in with the same bytecode shape as the game or library class of the same name, so the readers
 * in com.asdrucorp.intellip.language.bytecode are tested without the server jar (no network in tests, ever).
 */
package net.minecraft.network.chat;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

public final class Style {

    public static final class Serializer {

        public static final MapCodec<Style> MAP_CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
                TextColor.CODEC.optionalFieldOf("color").forGetter(style -> null),
                Codec.BOOL.optionalFieldOf("bold").forGetter(style -> null),
                ClickEvent.CODEC.optionalFieldOf("click_event").forGetter(style -> null),
                HoverEvent.CODEC.optionalFieldOf("hover_event").forGetter(style -> null)));
    }
}
