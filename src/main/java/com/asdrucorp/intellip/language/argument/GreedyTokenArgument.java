package com.asdrucorp.intellip.language.argument;

import com.asdrucorp.intellip.language.TokenKind;
import com.mojang.brigadier.StringReader;
import com.mojang.brigadier.exceptions.CommandSyntaxException;

/**
 * Fallback for parsers the IDE does not know yet. It reads one whitespace-delimited token, treating
 * bracket groups and quoted strings as atomic, so new Minecraft versions never break parsing.
 */
public final class GreedyTokenArgument extends TextArgument {

    @Override
    public TokenKind kind() {
        return TokenKind.PLAIN;
    }

    @Override
    protected void read(StringReader reader) throws CommandSyntaxException {
        Readers.readBalancedToken(reader);
    }
}
