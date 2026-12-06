package com.asdrucorp.intellip.language.argument;

import java.util.List;

/**
 * What the game's own code says about one argument parser, read from the server jar
 * ({@link com.asdrucorp.intellip.language.bytecode.GameArguments}): the registry it reads ids of and the words it
 * suggests. {@code commands.json} only names the parser; this fills in what the parser accepts.
 *
 * @param parser   the parser id, e.g. {@code minecraft:slot_source}
 * @param registry the registry the parser's ids come from ({@code minecraft:slot_source}), or null
 * @param values   the words the game suggests ({@code container.0}, {@code weapon.mainhand} …), possibly empty
 * @param codec    the static codec field the parser reads inline values with, as {@code owner.FIELD} with the owner's
 *                 internal name ({@code net/minecraft/world/level/storage/loot/functions/LootItemFunctions.DIRECT_CODEC}),
 *                 or null
 * @param closed   whether {@code values} are all the parser takes: only an enum's names are suggested
 *                 ({@code swing_animation}), and no registry
 */
public record GameArgumentInfo(String parser, String registry, List<String> values, String codec, boolean closed) {

    public GameArgumentInfo {
        values = List.copyOf(values);
    }

    public GameArgumentInfo(String parser, String registry, List<String> values) {
        this(parser, registry, values, null, false);
    }

    public GameArgumentInfo(String parser, String registry, List<String> values, String codec) {
        this(parser, registry, values, codec, false);
    }

    /** The class (internal name) of {@link #codec}, or null. */
    public String codecOwner() {
        return codec == null ? null : codec.substring(0, codec.lastIndexOf('.'));
    }

    /** The field name of {@link #codec}, or null. */
    public String codecField() {
        return codec == null ? null : codec.substring(codec.lastIndexOf('.') + 1);
    }
}
