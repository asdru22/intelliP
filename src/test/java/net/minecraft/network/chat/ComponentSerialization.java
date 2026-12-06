/*
 * Test fixture: a stand-in with the same bytecode shape as the game or library class of the same name, so the readers
 * in com.asdrucorp.intellip.language.bytecode are tested without the server jar (no network in tests, ever).
 */
package net.minecraft.network.chat;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.network.chat.contents.NbtContents;
import net.minecraft.network.chat.contents.PlainTextContents;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.util.ExtraCodecs;

import java.util.List;
import java.util.function.Function;

public class ComponentSerialization {

    public static final Codec<Object> CODEC = createCodec(new Codec<>() { });

    public static <T> MapCodec<T> createLegacyComponentMatcher(
            ExtraCodecs.LateBoundIdMapper<String, MapCodec<? extends T>> mapper,
            Function<T, MapCodec<? extends T>> codec, String key) {
        return new MapCodec<>();
    }

    private static Codec<Object> createCodec(Codec<Object> self) {
        ExtraCodecs.LateBoundIdMapper<String, MapCodec<? extends Object>> mapper = new ExtraCodecs.LateBoundIdMapper<>();
        bootstrap(mapper);
        MapCodec<Object> contents = createLegacyComponentMatcher(mapper, c -> null, "type");
        return RecordCodecBuilder.create(i -> i.group(
                contents.forGetter(c -> c),
                self.listOf().optionalFieldOf("extra", List.of()).forGetter(c -> List.of()),
                Style.Serializer.MAP_CODEC.forGetter(c -> null)));
    }

    private static void bootstrap(ExtraCodecs.LateBoundIdMapper<String, MapCodec<? extends Object>> mapper) {
        mapper.put("text", PlainTextContents.MAP_CODEC);
        mapper.put("translatable", TranslatableContents.MAP_CODEC);
        mapper.put("nbt", NbtContents.MAP_CODEC);
    }
}
