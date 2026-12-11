package com.asdrucorp.intellip.language.symbol;

/**
 * What a name written in a function (or a resource pack's {@code sounds.json}) stands for. Data packs never declare these in a file of their own: a scoreboard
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
    MACRO("macro parameter"),
    /** A team: created by {@code team add}, named by {@code minecraft:team} arguments and {@code team=} in selectors. */
    TEAM("team"),
    /** A boss bar ({@code ns:id}): created by {@code bossbar add}, also read by {@code execute store … bossbar}. */
    BOSSBAR("boss bar"),
    /** A stopwatch ({@code ns:id}): created by {@code stopwatch create}, tested by {@code execute if stopwatch}. */
    STOPWATCH("stopwatch"),
    /** A random sequence ({@code ns:id}) of {@code random}: the game creates one the first time it is used. */
    RANDOM_SEQUENCE("random sequence"),
    /** An attribute modifier id ({@code ns:id}): added by {@code attribute … modifier add}. */
    ATTRIBUTE_MODIFIER("attribute modifier"),
    /** A jigsaw target name ({@code ns:id}) of {@code place jigsaw}: jigsaw blocks of structure files define them. */
    JIGSAW("jigsaw name"),
    /**
     * A sound event ({@code ns:id}): a resource pack's {@code assets/<ns>/sounds.json} defines it (each key), played by
     * {@code playsound} and stopped by {@code stopsound}.
     */
    SOUND("sound event"),
    /**
     * A time marker ({@code ns:id}) of {@code time set} / {@code time of <clock> set}: a key of a timeline's
     * {@code time_markers} ({@code data/<ns>/timeline/*.json}) defines it.
     */
    TIME_MARKER("time marker");

    private final String label;

    SymbolKind(String label) {
        this.label = label;
    }

    /** How messages name it ({@code objective}, {@code macro parameter}). */
    public String label() {
        return label;
    }
}
