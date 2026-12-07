package com.asdrucorp.intellip.language.argument;

import com.asdrucorp.intellip.language.TokenKind;
import com.mojang.brigadier.StringReader;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CompletableFuture;

/**
 * Coordinate tuples: {@code block_pos} / {@code vec3} (3 parts, {@code ~} and {@code ^} allowed),
 * {@code vec2} / {@code column_pos} / {@code rotation} (2 parts, no local {@code ^}).
 */
public final class CoordinatesArgument extends TextArgument {

    private final int count;
    private final boolean allowLocal;
    private final boolean integers;

    public CoordinatesArgument(int count, boolean allowLocal, boolean integers) {
        this.count = count;
        this.allowLocal = allowLocal;
        this.integers = integers;
    }

    @Override
    public TokenKind kind() {
        return TokenKind.COORDINATE;
    }

    @Override
    protected void read(StringReader reader) throws CommandSyntaxException {
        boolean local = false;
        boolean world = false;
        for (int i = 0; i < count; i++) {
            if (i > 0) {
                if (!reader.canRead() || reader.peek() != ' ') {
                    throw Readers.error(reader, "Incomplete (expected " + count + " coordinates)");
                }
                reader.skip();
            }
            if (!reader.canRead()) {
                throw Readers.error(reader, "Expected a coordinate");
            }
            char c = reader.peek();
            if (c == '^') {
                if (!allowLocal) {
                    throw Readers.error(reader, "Local coordinates (^) are not allowed here");
                }
                local = true;
                reader.skip();
                readOptionalOffset(reader);
            } else if (c == '~') {
                world = true;
                reader.skip();
                readOptionalOffset(reader);
            } else {
                world = true;
                if (integers) {
                    reader.readInt();
                } else {
                    reader.readDouble();
                }
            }
            if (local && world) {
                throw Readers.error(reader, "Cannot mix world & local coordinates (everything must either use ^ or not)");
            }
        }
    }

    private static void readOptionalOffset(StringReader reader) throws CommandSyntaxException {
        if (reader.canRead() && reader.peek() != ' ') {
            reader.readDouble();
        }
    }

    @Override
    public <S> CompletableFuture<Suggestions> listSuggestions(CommandContext<S> context, SuggestionsBuilder builder) {
        List<String> candidates = new ArrayList<>();
        candidates.add(repeat("~"));
        if (allowLocal) {
            candidates.add(repeat("^"));
        }
        String typed = builder.getRemaining();
        for (String candidate : candidates) {
            if (candidate.startsWith(typed) && !candidate.equals(typed)) {
                builder.suggest(candidate);
            }
        }
        return builder.buildFuture();
    }

    private String repeat(String symbol) {
        return String.join(" ", Collections.nCopies(count, symbol));
    }

    @Override
    public List<String> getExamples() {
        return List.of(repeat("0"), repeat("~"), repeat("^"));
    }
}
