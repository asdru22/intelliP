package com.asdrucorp.intellip.language.argument;

import com.mojang.brigadier.LiteralMessage;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.exceptions.SimpleCommandExceptionType;

/**
 * A syntax error that covers {@code [cursor, end)} of its input, not the whole token at the cursor: a wrong value
 * inside {@code oak_stairs[facing=nort,half=top]} underlines {@code nort} only.
 */
public final class TokenSpanException extends CommandSyntaxException {

    private final int end;

    public TokenSpanException(String message, String input, int start, int end) {
        super(new SimpleCommandExceptionType(new LiteralMessage(message)), new LiteralMessage(message), input, start);
        this.end = end;
    }

    /** Where the covered text ends, in the same input the cursor refers to. */
    public int end() {
        return end;
    }
}
