package com.asdrucorp.intellip.language.argument;

import com.asdrucorp.intellip.language.TokenKind;
import com.mojang.brigadier.StringReader;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.regex.Pattern;

/**
 * A single whitespace-delimited word, optionally restricted to a closed set or a pattern. Covers
 * enum-like parsers ({@code gamemode}, {@code entity_anchor}, {@code operation} …), names
 * ({@code objective}, {@code team}) and simple values ({@code int_range}, {@code time}, {@code uuid}).
 */
public final class WordArgument extends TextArgument {

    private final TokenKind kind;
    private final String expected;
    private final List<String> allowed;
    private final List<String> suggestions;
    private final Pattern pattern;

    private WordArgument(TokenKind kind, String expected, List<String> allowed, List<String> suggestions,
                         Pattern pattern) {
        this.kind = kind;
        this.expected = expected;
        this.allowed = allowed;
        this.suggestions = suggestions;
        this.pattern = pattern;
    }

    /** Any word; {@code suggestions} are offered but not enforced. */
    public static WordArgument any(TokenKind kind, String expected, List<String> suggestions) {
        return new WordArgument(kind, expected, List.of(), suggestions, null);
    }

    /** One of {@code values}. */
    public static WordArgument oneOf(TokenKind kind, List<String> values) {
        return new WordArgument(kind, "one of " + String.join(", ", values), values, values, null);
    }

    /** One of {@code allowed}; only {@code suggested} are offered as completions. */
    public static WordArgument oneOf(TokenKind kind, List<String> allowed, List<String> suggested) {
        return new WordArgument(kind, "one of " + String.join(", ", suggested), allowed, suggested, null);
    }

    /** A word matching {@code regex}. */
    public static WordArgument matching(TokenKind kind, String expected, String regex, List<String> suggestions) {
        return new WordArgument(kind, expected, List.of(), suggestions, Pattern.compile(regex));
    }

    @Override
    public TokenKind kind() {
        return kind;
    }

    @Override
    protected void read(StringReader reader) throws CommandSyntaxException {
        int start = reader.getCursor();
        String word = Readers.readWord(reader, expected);
        boolean valid = (allowed.isEmpty() || allowed.contains(word))
                && (pattern == null || pattern.matcher(word).matches());
        if (!valid) {
            reader.setCursor(start);
            throw Readers.error(reader, "Invalid value '" + word + "', expected " + expected);
        }
    }

    @Override
    public <S> CompletableFuture<Suggestions> listSuggestions(CommandContext<S> context, SuggestionsBuilder builder) {
        return Readers.suggest(suggestions, builder);
    }

    @Override
    public List<String> getExamples() {
        return suggestions;
    }
}
