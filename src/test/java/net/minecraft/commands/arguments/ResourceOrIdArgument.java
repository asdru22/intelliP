/*
 * Test fixture: a stand-in with the same bytecode shape as the game or library class of the same name, so the readers
 * in com.asdrucorp.intellip.language.bytecode are tested without the server jar (no network in tests, ever).
 */
package net.minecraft.commands.arguments;

import com.mojang.brigadier.StringReader;
import com.mojang.brigadier.arguments.ArgumentType;
import com.mojang.serialization.Codec;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.storage.loot.functions.LootItemFunctions;

public class ResourceOrIdArgument implements ArgumentType<String> {

    public ResourceOrIdArgument(ResourceKey<Object> registry) {
    }

    public ResourceOrIdArgument(ResourceKey<Object> registry, Codec<Object> codec) {
    }

    @Override
    public String parse(StringReader reader) {
        return reader.readUnquotedString();
    }

    /** The codec inline values are read with is handed to the constructor next to the registry key. */
    public static class LootModifierArgument extends ResourceOrIdArgument {

        public LootModifierArgument() {
            super(Registries.ITEM_MODIFIER, LootItemFunctions.DIRECT_CODEC);
        }
    }
}
