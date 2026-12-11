package com.asdrucorp.intellip.language.argument;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The options an entity selector takes ({@code @e[type=zombie,predicate=ns:p]}): read from the game's
 * {@code EntitySelectorOptions.register("name", …)} calls ({@code bytecode/GameArguments.selectorOptions}), each with the
 * registry or data pack kind its value names when the option's code says so ({@code Registries.PREDICATE}).
 *
 * <p>{@link #EMPTY} (bundled grammar, unreadable jar) knows the options of 1.21 and their kinds, so nothing goes dark;
 * options the game names no kind for keep the default one ({@code advancements} reads ids it looks up on the server).
 *
 * @param kinds every option to the kind its value names ({@code minecraft:predicate},
 *              {@code minecraft:entity_type}), or {@code ""} for none
 * @param read  whether the names come from the game's code: only then is an unknown option an error
 */
public record SelectorOptions(Map<String, String> kinds, boolean read) {

    /** What each option's value names when the game's code does not say. */
    static final Map<String, String> DEFAULT_KINDS = Map.of(
            "predicate", "minecraft:predicate",
            "advancements", "minecraft:advancement",
            "type", "minecraft:entity_type");

    private static final List<String> DEFAULT_NAMES = List.of(
            "name", "distance", "level", "x", "y", "z", "dx", "dy", "dz", "x_rotation", "y_rotation", "limit", "sort",
            "gamemode", "team", "type", "tag", "nbt", "scores", "advancements", "predicate");

    public static final SelectorOptions EMPTY = of(DEFAULT_NAMES, Map.of(), false);

    public SelectorOptions {
        kinds = Map.copyOf(kinds);
    }

    /**
     * @param names the options, in order
     * @param found the kind the game's code names for some of them
     * @param read  whether {@code names} were read from the game
     */
    public static SelectorOptions of(List<String> names, Map<String, String> found, boolean read) {
        Map<String, String> kinds = new LinkedHashMap<>();
        for (String name : names) {
            kinds.put(name, found.getOrDefault(name, DEFAULT_KINDS.getOrDefault(name, "")));
        }
        return new SelectorOptions(kinds, read);
    }

    /** The option names, sorted. */
    public List<String> names() {
        return kinds.keySet().stream().sorted().toList();
    }

    public boolean has(String name) {
        return kinds.containsKey(name);
    }

    /** The kind the value of {@code option} names, or null. */
    public String kind(String option) {
        String kind = kinds.get(option);
        return kind == null || kind.isEmpty() ? null : kind;
    }
}
