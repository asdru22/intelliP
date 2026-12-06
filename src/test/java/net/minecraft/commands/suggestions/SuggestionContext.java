/*
 * Test fixture: a stand-in with the same bytecode shape as the game or library class of the same name, so the readers
 * in com.asdrucorp.intellip.language.bytecode are tested without the server jar (no network in tests, ever).
 */
package net.minecraft.commands.suggestions;

import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;

import java.util.concurrent.CompletableFuture;
import java.util.stream.Stream;

/** 26.4: where argument types hand their words (SharedSuggestionProvider before). */
public interface SuggestionContext {

    static CompletableFuture<Suggestions> suggest(Stream<String> values, SuggestionsBuilder builder) {
        values.forEach(builder::suggest);
        return builder.buildFuture();
    }
}
