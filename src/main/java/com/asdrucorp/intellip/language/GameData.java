package com.asdrucorp.intellip.language;

import java.util.List;

/**
 * What one Minecraft version says, apart from editing files: its name, its registries, its translation keys and where its
 * data packs keep each kind of resource. Presenters that only need these ask this port, not a {@link LanguageSupport}.
 */
public interface GameData {

    /** No version known: no registries, no translation keys, the default layout. */
    GameData EMPTY = new GameData() {
        @Override
        public String description() {
            return "";
        }
    };

    /** Short human-readable description of the grammar in use, e.g. "Minecraft 1.21.10". */
    String description();

    /** Every entry of a registry of this Minecraft version ({@code minecraft:sound_event}), as ids; empty if unknown. */
    default List<String> registryEntries(String registry) {
        return List.of();
    }

    /** The game's own translation keys (from the client jar's {@code en_us.json}), sorted; empty without it. */
    default List<String> vanillaTranslationKeys() {
        return List.of();
    }

    /** Where data packs of this Minecraft version keep each kind of resource. */
    default DataPackLayout dataPackLayout() {
        return DataPackLayout.DEFAULT;
    }

    /** How this version's loot tables name an entry's functions ({@code modifier} / {@code type} in 26.x). */
    default LootTableFormat lootTableFormat() {
        return LootTableFormat.CURRENT;
    }
}
