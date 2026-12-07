package com.asdrucorp.intellip.language;

import java.util.List;
import java.util.Set;
import java.util.TreeSet;

/**
 * The data-driven resources commands can refer to (functions, advancements, loot tables, predicates, enchantments,
 * biomes, tags …): a version's {@link DataPackLayout} applied to {@link DataPackContents}. Immutable.
 *
 * @param layout   where each kind of resource lives in the active Minecraft version
 * @param contents the vanilla data pack of that version, plus the open project's packs once known
 */
public record DataResources(DataPackLayout layout, DataPackContents contents) {

    public static final DataResources EMPTY = new DataResources(DataPackLayout.DEFAULT, DataPackContents.EMPTY);

    /** These resources with more files, for example the project's data packs on top of vanilla. */
    public DataResources plus(DataPackContents more) {
        return new DataResources(layout, contents.plus(more));
    }

    /** Ids of the elements of a kind ({@code function}, {@code minecraft:loot_table} …), sorted. */
    public List<String> elements(String kind) {
        DataPackLayout.Kind resolved = layout.kind(kind);
        List<String> files = resolved.folder() == null ? List.of() : contents.ids(resolved.folder(), resolved.extension());
        if (!DIMENSION.equals(kind)) {
            return files;
        }
        Set<String> all = new TreeSet<>(files);
        all.addAll(BUILT_IN_DIMENSIONS);
        return List.copyOf(all);
    }

    private static final String DIMENSION = "minecraft:dimension";

    /**
     * The game's own dimensions ({@code LevelStem.OVERWORLD} …): built in, never files of the vanilla data pack, so
     * dimension ids complete with these and the project's {@code dimension/} files.
     */
    public static final List<String> BUILT_IN_DIMENSIONS =
            List.of("minecraft:overworld", "minecraft:the_end", "minecraft:the_nether");

    /** Ids of the tags of a kind, without the leading {@code #}, sorted. */
    public List<String> tags(String kind) {
        DataPackLayout.Kind resolved = layout.kind(kind);
        return resolved.tagFolder() == null ? List.of() : contents.ids(resolved.tagFolder(), ".json");
    }
}
