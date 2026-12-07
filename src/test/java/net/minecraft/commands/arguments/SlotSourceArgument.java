/*
 * Test fixture: a stand-in with the same bytecode shape as the game or library class of the same name, so the readers
 * in com.asdrucorp.intellip.language.bytecode are tested without the server jar (no network in tests, ever).
 */
package net.minecraft.commands.arguments;

import com.mojang.brigadier.StringReader;
import com.mojang.brigadier.arguments.ArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.inventory.SlotRanges;
import net.minecraft.world.level.storage.loot.functions.LootItemFunctions;

import java.util.concurrent.CompletableFuture;

public class SlotSourceArgument implements ArgumentType<String> {

    private final ResourceOrIdArgument inner;

    public SlotSourceArgument() {
        this.inner = new ResourceOrIdArgument(Registries.SLOT_SOURCE, LootItemFunctions.DIRECT_CODEC);
    }

    @Override
    public String parse(StringReader reader) {
        return inner.parse(reader);
    }

    @Override
    public <S> CompletableFuture<Suggestions> listSuggestions(CommandContext<S> context, SuggestionsBuilder builder) {
        return SharedSuggestionProvider.suggest(SlotRanges.allNames(), builder);
    }
}
