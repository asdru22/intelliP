package com.asdrucorp.intellip.language.argument;

import com.mojang.brigadier.StringReader;
import com.mojang.brigadier.arguments.ArgumentType;
import com.mojang.brigadier.exceptions.CommandSyntaxException;

/**
 * Base class for the IDE's argument types. The IDE never executes commands, so the parsed value is
 * just the consumed text; what matters is how far the reader advances, the error when it cannot, the
 * highlighting and the suggestions.
 */
public abstract class TextArgument implements ArgumentType<String>, HighlightingArgumentType {

    @Override
    public final String parse(StringReader reader) throws CommandSyntaxException {
        int start = reader.getCursor();
        read(reader);
        return reader.getString().substring(start, reader.getCursor());
    }

    /** Advances {@code reader} past this argument or throws a syntax error. */
    protected abstract void read(StringReader reader) throws CommandSyntaxException;
}
