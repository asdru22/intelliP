package com.asdrucorp.intellip.structure;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * A structure file ({@code data/<ns>/structure/**.nbt}) as the game's {@code StructureTemplate.load} reads it: size,
 * block palette (or several, of which the game picks one at random: shipwrecks), blocks by palette index with optional
 * block entity NBT, and entities. Read as leniently as the game: missing parts are empty, a palette entry without
 * {@code id} (26.x) or {@code Name} (older versions) is air. Data versions are not upgraded.
 */
public record StructureTemplate(int dataVersion, Size size, List<List<BlockState>> palettes, List<Block> blocks,
                                List<Entity> entities) {

    public static final String AIR = "minecraft:air";

    public StructureTemplate {
        palettes = palettes.stream().map(List::copyOf).toList();
        blocks = List.copyOf(blocks);
        entities = List.copyOf(entities);
    }

    public record Size(int x, int y, int z) {
    }

    /** One palette entry: block id as written and its properties ({@code facing=north}). */
    public record BlockState(String name, Map<String, String> properties) {
        public BlockState {
            properties = Collections.unmodifiableMap(new LinkedHashMap<>(properties));
        }

        public boolean isAir() {
            return name.equals(AIR) || name.equals("air");
        }

        /** {@code minecraft:chest[facing=north,type=single]}, the form commands take. */
        @Override
        public String toString() {
            if (properties.isEmpty()) {
                return name;
            }
            StringBuilder text = new StringBuilder(name).append('[');
            properties.forEach((k, v) -> text.append(k).append('=').append(v).append(','));
            text.setCharAt(text.length() - 1, ']');
            return text.toString();
        }
    }

    /** A block at a position inside the structure; {@code nbt} is its block entity data, null when it has none. */
    public record Block(int x, int y, int z, int state, NbtTag.CompoundTag nbt) {
    }

    /** An entity: exact position, block position, and its saved data (with its {@code id}). */
    public record Entity(double x, double y, double z, int blockX, int blockY, int blockZ, NbtTag.CompoundTag nbt) {

        public String id() {
            return nbt.string("id", null);
        }
    }

    public static StructureTemplate read(Path file) throws IOException {
        return of(NbtIo.read(file).root());
    }

    public static StructureTemplate of(NbtTag.CompoundTag root) {
        NbtTag.ListTag sizeList = root.list("size");
        Size size = new Size(intAt(sizeList, 0), intAt(sizeList, 1), intAt(sizeList, 2));

        List<List<BlockState>> palettes = new ArrayList<>();
        if (root.get("palettes") instanceof NbtTag.ListTag many) {
            for (NbtTag palette : many.elements()) {
                if (palette instanceof NbtTag.ListTag list) {
                    palettes.add(palette(list));
                }
            }
        } else {
            palettes.add(palette(root.list("palette")));
        }

        List<Block> blocks = new ArrayList<>();
        for (NbtTag element : root.list("blocks").elements()) {
            if (element instanceof NbtTag.CompoundTag block) {
                NbtTag.ListTag pos = block.list("pos");
                NbtTag.CompoundTag nbt = block.get("nbt") instanceof NbtTag.CompoundTag c ? c : null;
                blocks.add(new Block(intAt(pos, 0), intAt(pos, 1), intAt(pos, 2), block.intValue("state", 0), nbt));
            }
        }

        List<Entity> entities = new ArrayList<>();
        for (NbtTag element : root.list("entities").elements()) {
            if (element instanceof NbtTag.CompoundTag entity) {
                NbtTag.ListTag pos = entity.list("pos");
                NbtTag.ListTag blockPos = entity.list("blockPos");
                entities.add(new Entity(doubleAt(pos, 0), doubleAt(pos, 1), doubleAt(pos, 2),
                        intAt(blockPos, 0), intAt(blockPos, 1), intAt(blockPos, 2), entity.compound("nbt")));
            }
        }
        return new StructureTemplate(root.intValue("DataVersion", 0), size, palettes, blocks, entities);
    }

    /** The first palette (the one the game uses unless it picks among several), empty when the file has none. */
    public List<BlockState> palette() {
        return palettes.isEmpty() ? List.of() : palettes.getFirst();
    }

    /** State of {@code block} in palette {@code palette}, null when its index is outside that palette. */
    public BlockState stateOf(Block block, int palette) {
        List<BlockState> states = palette < palettes.size() ? palettes.get(palette) : List.of();
        return block.state() >= 0 && block.state() < states.size() ? states.get(block.state()) : null;
    }

    private static List<BlockState> palette(NbtTag.ListTag list) {
        List<BlockState> states = new ArrayList<>(list.size());
        for (NbtTag element : list.elements()) {
            NbtTag.CompoundTag entry = element instanceof NbtTag.CompoundTag c ? c : NbtTag.CompoundTag.EMPTY;
            // 26.x writes block states as {id, properties}; older versions as {Name, Properties}
            Map<String, String> properties = new LinkedHashMap<>();
            NbtTag.CompoundTag written = entry.contains("properties") ? entry.compound("properties")
                    : entry.compound("Properties");
            written.entries().forEach((key, value) -> {
                if (value instanceof NbtTag.StringTag(String text)) {
                    properties.put(key, text);
                }
            });
            states.add(new BlockState(entry.string("id", entry.string("Name", AIR)), properties));
        }
        return states;
    }

    private static int intAt(NbtTag.ListTag list, int index) {
        return index < list.size() && list.get(index) instanceof NbtTag.Numeric n ? n.number().intValue() : 0;
    }

    private static double doubleAt(NbtTag.ListTag list, int index) {
        return index < list.size() && list.get(index) instanceof NbtTag.Numeric n ? n.number().doubleValue() : 0;
    }
}
