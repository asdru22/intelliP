package com.asdrucorp.intellip.language.symbol;

/**
 * One mention of a symbol in a text.
 *
 * @param start      where the name starts (line-relative inside line analysis, absolute in a document)
 * @param end        where it ends, exclusive
 * @param definition whether this mention creates or writes the symbol ({@code scoreboard objectives add}, {@code tag … add},
 *                   {@code data modify storage}, {@code $(name)} in a macro function) rather than only reading it
 */
public record SymbolUse(SymbolKey key, int start, int end, boolean definition) {

    /** The same mention, {@code delta} characters further on. */
    public SymbolUse shift(int delta) {
        return new SymbolUse(key, start + delta, end + delta, definition);
    }

    /** The same mention, with the scope given where the text alone could not tell it (a macro line's own function). */
    public SymbolUse withScope(String scope) {
        return new SymbolUse(new SymbolKey(key.kind(), scope, key.name()), start, end, definition);
    }
}
