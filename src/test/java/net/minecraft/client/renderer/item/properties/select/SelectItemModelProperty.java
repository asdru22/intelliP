/*
 * Test fixture: a stand-in with the same bytecode shape as the game or library class of the same name, so the readers
 * in com.asdrucorp.intellip.language.bytecode are tested without the server jar (no network in tests, ever).
 */
package net.minecraft.client.renderer.item.properties.select;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.client.renderer.item.SelectItemModel;

import java.util.List;

public interface SelectItemModelProperty<T> {

    /** Registered in an id mapper: no codec itself, but made by a factory from the property's codecs. */
    record Type<P extends SelectItemModelProperty<T>, T>(MapCodec<SelectItemModel.UnbakedSwitch<P, T>> switchCodec) {

        public static <P extends SelectItemModelProperty<T>, T> Type<P, T> create(MapCodec<P> propertyCodec,
                                                                                  Codec<T> valueCodec) {
            return new Type<>(RecordCodecBuilder.mapCodec(i -> i.group(
                    propertyCodec.forGetter(s -> null),
                    createCasesFieldCodec(valueCodec).forGetter(s -> null))));
        }

        public static <T> MapCodec<List<SelectItemModel.SwitchCase<T>>> createCasesFieldCodec(Codec<T> valueCodec) {
            return SelectItemModel.SwitchCase.codec(valueCodec).listOf().fieldOf("cases");
        }
    }
}
