/*
 * Test fixture: a stand-in with the same bytecode shape as the game or library class of the same name, so the readers
 * in com.asdrucorp.intellip.language.bytecode are tested without the server jar (no network in tests, ever).
 */
package net.minecraft.commands.synchronization;

import com.mojang.brigadier.arguments.BoolArgumentType;
import net.minecraft.commands.arguments.ResourceOrIdArgument;
import net.minecraft.commands.arguments.SlotArgument;
import net.minecraft.commands.arguments.SlotSourceArgument;
import net.minecraft.commands.arguments.SwingAnimationArgument;

import java.util.Map;

public final class ArgumentTypeInfos {

    public static void bootstrap(Map<String, Class<?>> registry) {
        register(registry, "brigadier:bool", BoolArgumentType.class);
        register(registry, "swing_animation", SwingAnimationArgument.class);
        register(registry, "slot_source", SlotSourceArgument.class);
        register(registry, "item_slot", SlotArgument.class);
        register(registry, "loot_modifier", ResourceOrIdArgument.LootModifierArgument.class);
    }

    private static void register(Map<String, Class<?>> registry, String name, Class<?> type) {
        registry.put(name, type);
    }
}
