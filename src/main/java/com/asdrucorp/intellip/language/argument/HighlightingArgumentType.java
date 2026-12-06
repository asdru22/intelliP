package com.asdrucorp.intellip.language.argument;

import com.asdrucorp.intellip.language.TokenKind;
import com.asdrucorp.intellip.language.TokenSink;

/**
 * Implemented by argument types that know how they should be highlighted. Types with inner structure
 * (SNBT, selectors with options, {@code block[state]{nbt}}) override {@link #highlight} to emit
 * several tokens.
 */
public interface HighlightingArgumentType {

    TokenKind kind();

    /** Emits tokens for the argument occupying {@code line[start, end)}. */
    default void highlight(String line, int start, int end, TokenSink sink) {
        sink.token(start, end, kind());
    }
}
