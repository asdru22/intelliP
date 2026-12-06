/*
 * Test fixture: a stand-in with the same bytecode shape as the game or library class of the same name, so the readers
 * in com.asdrucorp.intellip.language.bytecode are tested without the server jar (no network in tests, ever).
 */
package net.minecraft.client.renderer.item;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.client.renderer.item.properties.select.SelectItemModelProperties;
import net.minecraft.client.renderer.item.properties.select.SelectItemModelProperty;

import java.util.List;
import java.util.Optional;

public final class SelectItemModel {

    /** The select model: fields of its own, plus the dispatch on "property" inlined. */
    public record Unbaked(UnbakedSwitch<?, ?> unbakedSwitch, Optional<Object> fallback) {

        public static final MapCodec<Unbaked> MAP_CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
                UnbakedSwitch.MAP_CODEC.forGetter(Unbaked::unbakedSwitch),
                ItemModels.CODEC.optionalFieldOf("fallback").forGetter(Unbaked::fallback)));
    }

    public record UnbakedSwitch<P extends SelectItemModelProperty<T>, T>(P property, List<SwitchCase<T>> cases) {

        public static final MapCodec<UnbakedSwitch<?, ?>> MAP_CODEC = SelectItemModelProperties.CODEC.dispatchMap(
                "property", unbaked -> null, type -> null);
    }

    public record SwitchCase<T>(List<T> values, Object model) {

        public static <T> Codec<SwitchCase<T>> codec(Codec<T> valueCodec) {
            return RecordCodecBuilder.create(i -> i.group(
                    valueCodec.listOf().fieldOf("when").forGetter((SwitchCase<T> c) -> c.values()),
                    ItemModels.CODEC.fieldOf("model").forGetter((SwitchCase<T> c) -> c.model())));
        }
    }
}
