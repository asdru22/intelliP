package com.asdrucorp.intellip.language;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.ArgumentType;

import java.util.Map;
import java.util.Set;

/**
 * A loaded command grammar: a Brigadier dispatcher built from {@code commands.json}.
 *
 * @param dispatcher     the command tree
 * @param parserIds      parser id of each argument type instance (identity-keyed), for completion details
 * @param unknownParsers parser ids that fell back to {@code GreedyTokenArgument}
 * @param description    e.g. "Minecraft 1.21.10" or "bundled fallback grammar"
 */
public record CommandGrammar(
        CommandDispatcher<ParseSource> dispatcher,
        Map<ArgumentType<?>, String> parserIds,
        Set<String> unknownParsers,
        String description) {

    public String parserId(ArgumentType<?> type) {
        return parserIds.getOrDefault(type, "?");
    }
}
