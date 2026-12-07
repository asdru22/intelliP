/*
 * Test fixture: a stand-in with the same bytecode shape as the game or library class of the same name, so the readers
 * in com.asdrucorp.intellip.language.bytecode are tested without the server jar (no network in tests, ever).
 */
package net.minecraft.core.component;

import com.mojang.serialization.Codec;
import net.minecraft.network.chat.ComponentSerialization;
import net.minecraft.util.ExtraCodecs;
import net.minecraft.world.item.Rarity;
import net.minecraft.world.item.component.UseCooldown;

import java.util.List;
import java.util.function.UnaryOperator;

public class DataComponents {

    public static final DataComponentType<Object> CUSTOM_NAME = register("custom_name",
            builder -> builder.persistent(ComponentSerialization.CODEC).cacheEncoding());
    public static final DataComponentType<Object> ITEM_NAME = register("item_name",
            builder -> builder.persistent(ComponentSerialization.CODEC).cacheEncoding());
    public static final DataComponentType<List<Object>> LORE = register("lore",
            builder -> builder.persistent(ComponentSerialization.CODEC.listOf()));
    public static final DataComponentType<Integer> DAMAGE = register("damage",
            builder -> builder.persistent(Codec.INT).networkSynchronized(null));
    public static final DataComponentType<Integer> MAX_STACK_SIZE = register("max_stack_size",
            builder -> builder.persistent(ExtraCodecs.intRange(1, 99)).networkSynchronized(null));
    public static final DataComponentType<Rarity> RARITY = register("rarity",
            builder -> builder.persistent(Rarity.CODEC).networkSynchronized(null));
    public static final DataComponentType<UseCooldown> USE_COOLDOWN = register("use_cooldown",
            builder -> builder.persistent(UseCooldown.CODEC).networkSynchronized(null));
    public static final DataComponentType<Object> GLIDER = register("glider",
            builder -> builder.networkSynchronized(null));

    private static <T> DataComponentType<T> register(String name, UnaryOperator<DataComponentType.Builder<T>> builder) {
        return builder.apply(DataComponentType.builder()).build();
    }
}
