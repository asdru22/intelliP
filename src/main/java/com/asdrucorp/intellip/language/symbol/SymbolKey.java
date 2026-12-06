package com.asdrucorp.intellip.language.symbol;

/**
 * Which symbol a name is: its kind, its scope and its name. Two mentions with equal keys are the same symbol.
 *
 * @param scope the function id of a {@link SymbolKind#MACRO} parameter, the storage id of a
 *              {@link SymbolKind#STORAGE_PATH}; empty for the others (they are global to the world)
 */
public record SymbolKey(SymbolKind kind, String scope, String name) {

    public SymbolKey {
        scope = scope == null ? "" : scope;
    }

    public static SymbolKey of(SymbolKind kind, String name) {
        return new SymbolKey(kind, "", name);
    }

    /** {@code objective 'kills'}, {@code macro parameter 'id' of my_pack:spawn}: for messages and titles. */
    public String describe() {
        String what = kind.label() + " '" + name + "'";
        return scope.isEmpty() ? what : what + " of " + scope;
    }
}
