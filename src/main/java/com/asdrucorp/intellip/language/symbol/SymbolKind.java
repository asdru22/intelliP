package com.asdrucorp.intellip.language.symbol;

/**
 * What a name written in a function stands for. Data packs never declare these in a file of their own: a scoreboard
 * objective exists once some function runs {@code scoreboard objectives add}, an entity tag once some function runs
 * {@code tag … add}, a storage once something writes to it.
 */
public enum SymbolKind {
    /** A scoreboard objective: created by {@code scoreboard objectives add}. */
    OBJECTIVE("objective"),
    /** An entity tag: added by {@code tag <targets> add}, tested by {@code tag=} in selectors. */
    TAG("tag"),
    /** A command storage: written by {@code data modify|merge storage} and {@code execute store … storage}. */
    STORAGE("storage"),
    /**
     * A path inside a storage ({@code scope} is the storage id, the name its keys joined with {@code .}, a list step written
     * {@code []}): only completed, never linked.
     */
    STORAGE_PATH("storage path"),
    /**
     * A parameter of a macro function ({@code scope} is the function id): defined by {@code $(name)} in the function,
     * used by the keys of {@code function <id> {name: …}}.
     */
    MACRO("macro parameter");

    private final String label;

    SymbolKind(String label) {
        this.label = label;
    }

    /** How messages name it ({@code objective}, {@code macro parameter}). */
    public String label() {
        return label;
    }
}
