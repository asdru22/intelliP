package com.asdrucorp.intellip.language;

/**
 * The single vocabulary for semantic highlighting. The view maps each kind to a color;
 * nothing else in the code base should invent its own categories.
 */
public enum TokenKind {
    /** A root literal: the command name ({@code give}, {@code execute}). */
    COMMAND,
    /** Any non-root literal ({@code as}, {@code run}, {@code objectives}). */
    LITERAL,
    /** Entity selector variable ({@code @e}) or a player name in a selector position. */
    SELECTOR,
    NUMBER,
    /** Absolute, relative ({@code ~}) or local ({@code ^}) coordinates. */
    COORDINATE,
    /** Namespaced ids: {@code minecraft:stone}, {@code #minecraft:logs}, {@code my_pack:tick}. */
    RESOURCE_LOCATION,
    STRING,
    /** Keys inside SNBT compounds and selector option names. */
    NBT_KEY,
    BOOLEAN,
    OPERATOR,
    /** User-chosen names: scoreboard objectives, teams, tags, storage paths. */
    IDENTIFIER,
    /** Free text such as {@code say} messages. */
    TEXT,
    /** Brackets, commas, equals signs and other structure characters. */
    PUNCTUATION,
    COMMENT,
    /** The {@code $} prefix of a macro line and {@code $(name)} placeholders. */
    MACRO,
    ERROR,
    PLAIN
}
