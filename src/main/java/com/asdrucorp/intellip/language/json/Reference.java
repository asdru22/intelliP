package com.asdrucorp.intellip.language.json;

/**
 * What the strings at a {@link Shape} name.
 *
 * @param id       a registry id from {@code registries.json} ({@code minecraft:item}) or a data pack kind
 *                 ({@code function}, {@code minecraft:loot_table}, {@code minecraft:worldgen/biome})
 * @param registry whether {@code id} is a registry of {@code registries.json}, whose entries are known exactly; data pack
 *                 kinds also take the project's own files
 * @param tags     whether tags ({@code #minecraft:logs}) are written here
 * @param extension whether the files of a resource pack folder are written with their extension ({@code
 *                  "file": "minecraft:font/ascii.png"}), as vanilla does at this position
 * @param strict   whether every string vanilla writes here is an entry of a registry, so an unknown one is worth a warning
 * @param tagIds   whether only tags of {@code id} are named here, written without {@code #} ({@code TagKey.codec})
 */
public record Reference(String id, boolean registry, boolean tags, boolean strict, boolean extension, boolean tagIds) {

    public Reference(String id, boolean registry, boolean tags, boolean strict) {
        this(id, registry, tags, strict, false, false);
    }

    public Reference(String id, boolean registry, boolean tags, boolean strict, boolean extension) {
        this(id, registry, tags, strict, extension, false);
    }

    /**
     * {@code minecraft:item -> item}, {@code minecraft:worldgen/biome -> worldgen/biome}, {@code mapper:item_models ->
     * item_models}, {@code assets/textures -> textures}, others unchanged.
     */
    public String shortName() {
        for (String prefix : new String[] {"minecraft:", "mapper:", AssetKinds.PREFIX}) {
            if (id.startsWith(prefix)) {
                return id.substring(prefix.length());
            }
        }
        return id;
    }
}
