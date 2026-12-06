package com.asdrucorp.intellip.ui.explorer;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * What a folder of a pack holds, read from its name and where it sits: {@code data/<ns>/loot_table} is the loot tables,
 * {@code assets/<ns>/textures/block} is still textures. Pure logic, so it needs no Swing.
 */
enum FolderKind {
    DATA, ASSETS, NAMESPACE,
    FUNCTION, ADVANCEMENT, RECIPE, LOOT_TABLE, PREDICATE, ITEM_MODIFIER, STRUCTURE, TAGS, DIMENSION, WORLDGEN,
    ENCHANTMENT, DAMAGE_TYPE, CHAT_TYPE, JUKEBOX_SONG, TRIM, BANNER_PATTERN, PAINTING,
    TEXTURES, MODELS, BLOCKSTATES, ITEMS, SOUNDS, LANG, FONT, SHADERS, PARTICLES, ATLASES, EQUIPMENT;

    private static final Map<String, FolderKind> BY_NAME = Map.ofEntries(
            Map.entry("function", FUNCTION), Map.entry("functions", FUNCTION),
            Map.entry("advancement", ADVANCEMENT), Map.entry("advancements", ADVANCEMENT),
            Map.entry("recipe", RECIPE), Map.entry("recipes", RECIPE),
            Map.entry("loot_table", LOOT_TABLE), Map.entry("loot_tables", LOOT_TABLE),
            Map.entry("predicate", PREDICATE), Map.entry("predicates", PREDICATE),
            Map.entry("item_modifier", ITEM_MODIFIER), Map.entry("item_modifiers", ITEM_MODIFIER),
            Map.entry("structure", STRUCTURE), Map.entry("structures", STRUCTURE),
            Map.entry("tags", TAGS),
            Map.entry("dimension", DIMENSION), Map.entry("dimension_type", DIMENSION),
            Map.entry("worldgen", WORLDGEN),
            Map.entry("enchantment", ENCHANTMENT), Map.entry("enchantment_provider", ENCHANTMENT),
            Map.entry("damage_type", DAMAGE_TYPE),
            Map.entry("chat_type", CHAT_TYPE),
            Map.entry("jukebox_song", JUKEBOX_SONG),
            Map.entry("trim_pattern", TRIM), Map.entry("trim_material", TRIM),
            Map.entry("banner_pattern", BANNER_PATTERN),
            Map.entry("painting_variant", PAINTING),
            Map.entry("textures", TEXTURES),
            Map.entry("models", MODELS),
            Map.entry("blockstates", BLOCKSTATES),
            Map.entry("items", ITEMS),
            Map.entry("sounds", SOUNDS),
            Map.entry("lang", LANG),
            Map.entry("font", FONT),
            Map.entry("shaders", SHADERS), Map.entry("post_effect", SHADERS),
            Map.entry("particles", PARTICLES),
            Map.entry("atlases", ATLASES),
            Map.entry("equipment", EQUIPMENT));

    /**
     * The kind of folder {@code name}, or {@code null} for a plain one.
     *
     * @param ancestors the names of the folders above it, outermost first
     */
    static FolderKind of(String name, List<String> ancestors) {
        int root = -1;
        for (int i = 0; i < ancestors.size() && root < 0; i++) {
            if (isRoot(ancestors.get(i))) {
                root = i;
            }
        }
        if (root < 0) {
            return isRoot(name) ? rootKind(name) : null;
        }
        // ancestors[root + 1] (or the folder itself) is the namespace; the outermost kind below it wins.
        for (int i = root + 2; i < ancestors.size(); i++) {
            FolderKind kind = BY_NAME.get(lower(ancestors.get(i)));
            if (kind != null) {
                return kind;
            }
        }
        return root + 1 < ancestors.size() ? BY_NAME.get(lower(name)) : NAMESPACE;
    }

    /** Valid folders right below a namespace that have no icon of their own (newer registries, resource pack extras). */
    private static final Set<String> OTHER_KNOWN = Set.of(
            "dialog", "timeline", "world_clock", "instrument", "trial_spawner", "test_environment", "test_instance",
            "wolf_variant", "wolf_sound_variant", "cat_variant", "frog_variant", "pig_variant", "cow_variant",
            "chicken_variant", "zombie_nautilus_variant", "texts", "waypoint_style");

    /**
     * Whether {@code name} sits right below a namespace ({@code data/<ns>/<name>}) but is no folder the game reads, or is
     * spelled with the wrong case (the game's folders are lower case): a likely typo such as {@code lot_tables} or
     * {@code advencementS}. Only the level below the namespace is judged; deeper folders are free names.
     *
     * <p>Below {@code data/} the game's own layout decides ({@code dataFolders}, from the version's {@code datapack.json}),
     * so new registries ({@code slot_source}) are never flagged; the built-in list is only used until it is known.
     * Resource packs keep the built-in list: the server jar knows nothing about assets.
     *
     * @param ancestors   the names of the folders above it, outermost first
     * @param dataFolders the folders the active version reads below {@code data/<namespace>/}, or null
     */
    static boolean isMisspelled(String name, List<String> ancestors, Set<String> dataFolders) {
        int root = -1;
        for (int i = 0; i < ancestors.size() && root < 0; i++) {
            if (isRoot(ancestors.get(i))) {
                root = i;
            }
        }
        if (root < 0 || ancestors.size() != root + 2) {
            return false;
        }
        if (dataFolders != null && rootKind(ancestors.get(root)) == DATA) {
            return !dataFolders.contains(name);
        }
        return !BY_NAME.containsKey(name) && !OTHER_KNOWN.contains(name);
    }

    private static boolean isRoot(String name) {
        String lower = lower(name);
        return lower.equals("data") || lower.equals("assets");
    }

    private static FolderKind rootKind(String name) {
        return lower(name).equals("data") ? DATA : ASSETS;
    }

    private static String lower(String name) {
        return name.toLowerCase(Locale.ROOT);
    }
}
