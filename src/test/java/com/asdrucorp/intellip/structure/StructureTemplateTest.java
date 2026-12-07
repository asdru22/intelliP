package com.asdrucorp.intellip.structure;

import static java.util.Objects.requireNonNull;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class StructureTemplateTest {

    private static NbtTag.ListTag ints(int... values) {
        return NbtTag.ListTag.of(Arrays.stream(values).mapToObj(NbtTag.IntTag::new).toList());
    }

    private static NbtTag.ListTag doubles(double... values) {
        return NbtTag.ListTag.of(Arrays.stream(values).mapToObj(NbtTag.DoubleTag::new).toList());
    }

    private static NbtTag.CompoundTag compound(Object... keysAndValues) {
        Map<String, NbtTag> entries = new LinkedHashMap<>();
        for (int i = 0; i < keysAndValues.length; i += 2) {
            entries.put((String) keysAndValues[i], (NbtTag) keysAndValues[i + 1]);
        }
        return new NbtTag.CompoundTag(entries);
    }

    private static NbtTag.StringTag string(String value) {
        return new NbtTag.StringTag(value);
    }

    @Test
    void readsWhatTheGameSaves() throws IOException {
        NbtTag.CompoundTag root = compound(
                "DataVersion", new NbtTag.IntTag(4671),
                "size", ints(2, 1, 1),
                "palette", NbtTag.ListTag.of(List.of(
                        compound("Name", string("minecraft:stone")),
                        compound("Name", string("minecraft:chest"),
                                "Properties", compound("facing", string("north"), "type", string("single"))))),
                "blocks", NbtTag.ListTag.of(List.of(
                        compound("pos", ints(0, 0, 0), "state", new NbtTag.IntTag(0)),
                        compound("pos", ints(1, 0, 0), "state", new NbtTag.IntTag(1),
                                "nbt", compound("LootTable", string("minecraft:chests/simple_dungeon"))))),
                "entities", NbtTag.ListTag.of(List.of(
                        compound("pos", doubles(0.5, 1, 0.5), "blockPos", ints(0, 1, 0),
                                "nbt", compound("id", string("minecraft:armor_stand"))))));
        byte[] file = NbtIo.write(new NbtIo.NbtFile("", root, NbtIo.Compression.GZIP));

        StructureTemplate structure = StructureTemplate.of(NbtIo.read(file).root());

        assertThat(structure.dataVersion()).isEqualTo(4671);
        assertThat(structure.size()).isEqualTo(new StructureTemplate.Size(2, 1, 1));
        assertThat(structure.palette()).extracting(Object::toString)
                .containsExactly("minecraft:stone", "minecraft:chest[facing=north,type=single]");
        assertThat(structure.blocks()).hasSize(2);
        StructureTemplate.Block chest = structure.blocks().get(1);
        assertThat(chest.x()).isEqualTo(1);
        assertThat(requireNonNull(structure.stateOf(chest, 0)).name()).isEqualTo("minecraft:chest");
        assertThat(chest.nbt().string("LootTable", null)).isEqualTo("minecraft:chests/simple_dungeon");
        assertThat(structure.blocks().getFirst().nbt()).isNull();
        StructureTemplate.Entity stand = structure.entities().getFirst();
        assertThat(stand.id()).isEqualTo("minecraft:armor_stand");
        assertThat(stand.y()).isEqualTo(1.0);
        assertThat(stand.blockY()).isEqualTo(1);
    }

    @Test
    void severalPalettesAreKept() {
        NbtTag.CompoundTag root = compound("palettes", NbtTag.ListTag.of(List.of(
                NbtTag.ListTag.of(List.of(compound("Name", string("minecraft:oak_planks")))),
                NbtTag.ListTag.of(List.of(compound("Name", string("minecraft:spruce_planks")))))));

        StructureTemplate structure = StructureTemplate.of(root);

        assertThat(structure.palettes()).hasSize(2);
        assertThat(structure.palettes().get(1).getFirst().name()).isEqualTo("minecraft:spruce_planks");
    }

    @Test
    void readsTheBlockStateFormOf26() {
        NbtTag.CompoundTag root = compound("palette", NbtTag.ListTag.of(List.of(
                compound("id", string("minecraft:furnace"),
                        "properties", compound("facing", string("east"), "lit", string("false"))))));

        StructureTemplate structure = StructureTemplate.of(root);

        assertThat(structure.palette()).extracting(Object::toString)
                .containsExactly("minecraft:furnace[facing=east,lit=false]");
    }

    @Test
    void lenientLikeTheGame() {
        NbtTag.CompoundTag root = compound(
                "palette", NbtTag.ListTag.of(List.of(compound())),
                "blocks", NbtTag.ListTag.of(List.of(compound("state", new NbtTag.IntTag(5)))));

        StructureTemplate structure = StructureTemplate.of(root);

        assertThat(structure.size()).isEqualTo(new StructureTemplate.Size(0, 0, 0));
        assertThat(structure.palette().getFirst().isAir()).isTrue();
        assertThat(structure.stateOf(structure.blocks().getFirst(), 0)).isNull();
        assertThat(structure.entities()).isEmpty();
    }
}
