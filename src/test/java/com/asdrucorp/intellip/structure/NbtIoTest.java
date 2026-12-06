package com.asdrucorp.intellip.structure;

import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.GZIPOutputStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class NbtIoTest {

    /** Every tag type once, nested. */
    private static NbtTag.CompoundTag everything() {
        Map<String, NbtTag> inner = new LinkedHashMap<>();
        inner.put("name", new NbtTag.StringTag("Bananrama ✓ \0 𝄞"));
        Map<String, NbtTag> root = new LinkedHashMap<>();
        root.put("byte", new NbtTag.ByteTag((byte) -7));
        root.put("short", new NbtTag.ShortTag((short) 300));
        root.put("int", new NbtTag.IntTag(123456));
        root.put("long", new NbtTag.LongTag(1L << 40));
        root.put("float", new NbtTag.FloatTag(0.5f));
        root.put("double", new NbtTag.DoubleTag(-2.25));
        root.put("bytes", new NbtTag.ByteArrayTag(new byte[]{1, 2, 3}));
        root.put("ints", new NbtTag.IntArrayTag(new int[]{-1, 0, 1}));
        root.put("longs", new NbtTag.LongArrayTag(new long[]{Long.MIN_VALUE, Long.MAX_VALUE}));
        root.put("list", NbtTag.ListTag.of(List.of(new NbtTag.IntTag(1), new NbtTag.IntTag(2))));
        root.put("empty", new NbtTag.ListTag(NbtTag.END, List.of()));
        root.put("compounds", NbtTag.ListTag.of(List.of(new NbtTag.CompoundTag(inner))));
        root.put("inner", new NbtTag.CompoundTag(inner));
        return new NbtTag.CompoundTag(root);
    }

    @Test
    void roundTripsEveryTagWithEveryCompression() throws IOException {
        for (NbtIo.Compression compression : NbtIo.Compression.values()) {
            NbtIo.NbtFile file = new NbtIo.NbtFile("root", everything(), compression);
            NbtIo.NbtFile read = NbtIo.read(NbtIo.write(file));

            assertThat(read).isEqualTo(file);
            assertThat(read.root().entries().keySet()).containsExactlyElementsOf(everything().entries().keySet());
        }
    }

    @Test
    void readsBytesWrittenByHandLikeTheGame() throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (DataOutputStream out = new DataOutputStream(new GZIPOutputStream(bytes))) {
            out.writeByte(10);
            out.writeUTF("");
            out.writeByte(3);
            out.writeUTF("DataVersion");
            out.writeInt(4671);
            out.writeByte(9);
            out.writeUTF("size");
            out.writeByte(3);
            out.writeInt(3);
            out.writeInt(1);
            out.writeInt(2);
            out.writeInt(3);
            out.writeByte(0);
        }
        NbtIo.NbtFile file = NbtIo.read(bytes.toByteArray());

        assertThat(file.compression()).isEqualTo(NbtIo.Compression.GZIP);
        assertThat(file.name()).isEmpty();
        assertThat(file.root().intValue("DataVersion", 0)).isEqualTo(4671);
        assertThat(file.root().list("size").elements())
                .containsExactly(new NbtTag.IntTag(1), new NbtTag.IntTag(2), new NbtTag.IntTag(3));
    }

    @Test
    void refusesBrokenFiles() {
        assertThatThrownBy(() -> NbtIo.read(new byte[0])).hasMessageContaining("empty");
        assertThatThrownBy(() -> NbtIo.read(new byte[]{8, 0, 0, 0, 0})).hasMessageContaining("TAG_String");
        assertThatThrownBy(() -> NbtIo.read(new byte[]{10, 0, 0, 1, 0, 1, 'a'})).hasMessageContaining("ends");
        assertThatThrownBy(() -> NbtIo.read(new byte[]{10, 0, 0, 42, 0, 1, 'a'})).hasMessageContaining("unknown tag id 42");
        assertThatThrownBy(() -> NbtIo.read(new byte[]{0x1F, (byte) 0x8B, 1, 2, 3})).isInstanceOf(IOException.class);
    }

    @Test
    void lengthsPastTheEndAreRefusedBeforeAllocating() {
        // int array claiming 2^30 elements, list of ints claiming as many
        byte[] array = {10, 0, 0, 11, 0, 1, 'a', 0x40, 0, 0, 0, 0};
        byte[] list = {10, 0, 0, 9, 0, 1, 'a', 3, 0x40, 0, 0, 0, 0};
        byte[] negative = {10, 0, 0, 7, 0, 1, 'a', (byte) 0xFF, (byte) 0xFF, (byte) 0xFF, (byte) 0xFF, 0};

        assertThatThrownBy(() -> NbtIo.read(array)).hasMessageContaining("runs past the end");
        assertThatThrownBy(() -> NbtIo.read(list)).hasMessageContaining("runs past the end");
        assertThatThrownBy(() -> NbtIo.read(negative)).hasMessageContaining("negative length");
    }

    @Test
    void untypedNonEmptyListIsRefused() {
        byte[] list = {10, 0, 0, 9, 0, 1, 'a', 0, 0, 0, 0, 2, 0, 0, 0};

        assertThatThrownBy(() -> NbtIo.read(list)).hasMessageContaining("without an element type");
    }

    @Test
    void nestingDeeperThanTheGameAllowsIsRefused() throws IOException {
        NbtTag tag = new NbtTag.IntTag(0);
        for (int i = 0; i < NbtIo.MAX_DEPTH + 2; i++) {
            tag = NbtTag.ListTag.of(List.of(tag));
        }
        byte[] data = NbtIo.write(new NbtIo.NbtFile("", new NbtTag.CompoundTag(Map.of("a", tag)),
                NbtIo.Compression.NONE));

        assertThatThrownBy(() -> NbtIo.read(data)).hasMessageContaining("nested deeper");
    }

    @Test
    void recognizesCompression() {
        assertThat(NbtIo.compressionOf(new byte[]{0x1F, (byte) 0x8B})).isEqualTo(NbtIo.Compression.GZIP);
        assertThat(NbtIo.compressionOf(new byte[]{0x78, (byte) 0x9C})).isEqualTo(NbtIo.Compression.ZLIB);
        assertThat(NbtIo.compressionOf(new byte[]{10, 0})).isEqualTo(NbtIo.Compression.NONE);
    }

    @Test
    void listsRefuseMixedElements() {
        assertThatThrownBy(() -> new NbtTag.ListTag(NbtTag.INT, List.of(new NbtTag.ByteTag((byte) 1))))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
