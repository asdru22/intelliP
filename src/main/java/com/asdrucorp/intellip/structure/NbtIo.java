package com.asdrucorp.intellip.structure;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UTFDataFormatException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.zip.DeflaterOutputStream;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;
import java.util.zip.InflaterInputStream;
import java.util.zip.ZipException;

/**
 * Reads and writes Minecraft's binary NBT files (Java edition: big endian, modified UTF-8 strings, a named compound at
 * the root). Structure files ({@code .nbt}) are gzip compressed; zlib and uncompressed data are recognized too.
 * <p>
 * Everything is read into memory first, so no length in the file can make the reader allocate more than the data holds.
 * Nesting is limited to {@link #MAX_DEPTH} like the game.
 */
public final class NbtIo {

    /** Larger files are not opened. */
    public static final long MAX_FILE_BYTES = 32L * 1024 * 1024;
    /** At most this much data after decompression. */
    static final int MAX_DECOMPRESSED_BYTES = 256 * 1024 * 1024;
    /** The game's own limit ({@code NbtAccounter}). */
    static final int MAX_DEPTH = 512;

    public enum Compression {
        GZIP, ZLIB, NONE
    }

    /** A whole file: the root compound, its name (empty in files the game writes) and how it was compressed. */
    public record NbtFile(String name, NbtTag.CompoundTag root, Compression compression) {
    }

    private NbtIo() {
    }

    public static boolean isNbt(Path file) {
        Path name = file.getFileName();
        return name != null && name.toString().toLowerCase(Locale.ROOT).endsWith(".nbt");
    }

    public static NbtFile read(Path file) throws IOException {
        if (Files.size(file) > MAX_FILE_BYTES) {
            throw new IOException("the file is larger than " + MAX_FILE_BYTES / (1024 * 1024) + " MB");
        }
        return read(Files.readAllBytes(file));
    }

    public static NbtFile read(byte[] data) throws IOException {
        if (data.length == 0) {
            throw new IOException("the file is empty");
        }
        Compression compression = compressionOf(data);
        byte[] raw = switch (compression) {
            case GZIP -> inflate(new GZIPInputStream(new ByteArrayInputStream(data)));
            case ZLIB -> inflate(new InflaterInputStream(new ByteArrayInputStream(data)));
            case NONE -> data;
        };
        DataInputStream in = new DataInputStream(new ByteArrayInputStream(raw));
        byte type = in.readByte();
        if (type != NbtTag.COMPOUND) {
            throw new IOException("the root tag is " + NbtTag.name(type) + ", not TAG_Compound");
        }
        try {
            String name = in.readUTF();
            NbtTag.CompoundTag root = (NbtTag.CompoundTag) new Reader(in).payload(type, 0);
            return new NbtFile(name, root, compression);
        } catch (EOFException e) {
            throw new IOException("the file ends in the middle of a tag", e);
        } catch (UTFDataFormatException e) {
            throw new IOException("bad string: " + e.getMessage(), e);
        }
    }

    public static byte[] write(NbtFile file) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (OutputStream sink = switch (file.compression()) {
            case GZIP -> new GZIPOutputStream(bytes);
            case ZLIB -> new DeflaterOutputStream(bytes);
            case NONE -> bytes;
        }) {
            DataOutputStream out = new DataOutputStream(sink);
            out.writeByte(NbtTag.COMPOUND);
            out.writeUTF(file.name());
            payload(out, file.root());
            out.flush();
        }
        return bytes.toByteArray();
    }

    static Compression compressionOf(byte[] data) {
        if (data.length >= 2 && (data[0] & 0xFF) == 0x1F && (data[1] & 0xFF) == 0x8B) {
            return Compression.GZIP;
        }
        if (data.length >= 2 && (data[0] & 0x0F) == 8 && (((data[0] & 0xFF) << 8) | (data[1] & 0xFF)) % 31 == 0) {
            return Compression.ZLIB;
        }
        return Compression.NONE;
    }

    private static byte[] inflate(InputStream in) throws IOException {
        try (in) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[64 * 1024];
            int total = 0;
            int n;
            while ((n = in.read(buffer)) > 0) {
                total += n;
                if (total > MAX_DECOMPRESSED_BYTES || total < 0) {
                    throw new IOException("the file holds more than "
                            + MAX_DECOMPRESSED_BYTES / (1024 * 1024) + " MB of data");
                }
                out.write(buffer, 0, n);
            }
            return out.toByteArray();
        } catch (ZipException e) {
            throw new IOException("broken compressed data: " + e.getMessage(), e);
        }
    }

    private record Reader(DataInputStream in) {

        NbtTag payload(byte type, int depth) throws IOException {
            if (depth > MAX_DEPTH) {
                throw new IOException("tags nested deeper than " + MAX_DEPTH);
            }
            return switch (type) {
                case NbtTag.BYTE -> new NbtTag.ByteTag(in.readByte());
                case NbtTag.SHORT -> new NbtTag.ShortTag(in.readShort());
                case NbtTag.INT -> new NbtTag.IntTag(in.readInt());
                case NbtTag.LONG -> new NbtTag.LongTag(in.readLong());
                case NbtTag.FLOAT -> new NbtTag.FloatTag(in.readFloat());
                case NbtTag.DOUBLE -> new NbtTag.DoubleTag(in.readDouble());
                case NbtTag.STRING -> new NbtTag.StringTag(in.readUTF());
                case NbtTag.BYTE_ARRAY -> {
                    byte[] value = new byte[length(1)];
                    in.readFully(value);
                    yield new NbtTag.ByteArrayTag(value);
                }
                case NbtTag.INT_ARRAY -> {
                    int[] value = new int[length(4)];
                    for (int i = 0; i < value.length; i++) {
                        value[i] = in.readInt();
                    }
                    yield new NbtTag.IntArrayTag(value);
                }
                case NbtTag.LONG_ARRAY -> {
                    long[] value = new long[length(8)];
                    for (int i = 0; i < value.length; i++) {
                        value[i] = in.readLong();
                    }
                    yield new NbtTag.LongArrayTag(value);
                }
                case NbtTag.LIST -> {
                    byte elementType = in.readByte();
                    int length = length(minimumSize(elementType));
                    if (elementType == NbtTag.END && length > 0) {
                        throw new IOException("list of " + length + " elements without an element type");
                    }
                    List<NbtTag> elements = new ArrayList<>(length);
                    for (int i = 0; i < length; i++) {
                        elements.add(payload(elementType, depth + 1));
                    }
                    yield new NbtTag.ListTag(elementType, elements);
                }
                case NbtTag.COMPOUND -> {
                    Map<String, NbtTag> entries = new LinkedHashMap<>();
                    byte entryType;
                    while ((entryType = in.readByte()) != NbtTag.END) {
                        String key = in.readUTF();
                        entries.put(key, payload(entryType, depth + 1));
                    }
                    yield new NbtTag.CompoundTag(entries);
                }
                default -> throw new IOException("unknown tag id " + type);
            };
        }

        /** Reads an element count and checks the rest of the data can hold that many elements. */
        private int length(int elementSize) throws IOException {
            int length = in.readInt();
            if (length < 0) {
                throw new IOException("negative length " + length);
            }
            if ((long) length * elementSize > in.available()) {
                throw new IOException("length " + length + " runs past the end of the file");
            }
            return length;
        }

        private static int minimumSize(byte type) throws IOException {
            return switch (type) {
                case NbtTag.END, NbtTag.BYTE, NbtTag.COMPOUND -> 1;
                case NbtTag.SHORT, NbtTag.STRING -> 2;
                case NbtTag.INT, NbtTag.FLOAT, NbtTag.BYTE_ARRAY, NbtTag.INT_ARRAY, NbtTag.LONG_ARRAY -> 4;
                case NbtTag.LONG, NbtTag.DOUBLE -> 8;
                case NbtTag.LIST -> 5;
                default -> throw new IOException("unknown tag id " + type);
            };
        }
    }

    private static void payload(DataOutputStream out, NbtTag tag) throws IOException {
        switch (tag) {
            case NbtTag.ByteTag t -> out.writeByte(t.value());
            case NbtTag.ShortTag t -> out.writeShort(t.value());
            case NbtTag.IntTag t -> out.writeInt(t.value());
            case NbtTag.LongTag t -> out.writeLong(t.value());
            case NbtTag.FloatTag t -> out.writeFloat(t.value());
            case NbtTag.DoubleTag t -> out.writeDouble(t.value());
            case NbtTag.StringTag t -> out.writeUTF(t.value());
            case NbtTag.ByteArrayTag t -> {
                out.writeInt(t.length());
                out.write(t.value());
            }
            case NbtTag.IntArrayTag t -> {
                out.writeInt(t.length());
                for (int v : t.value()) {
                    out.writeInt(v);
                }
            }
            case NbtTag.LongArrayTag t -> {
                out.writeInt(t.length());
                for (long v : t.value()) {
                    out.writeLong(v);
                }
            }
            case NbtTag.ListTag t -> {
                out.writeByte(t.elementType());
                out.writeInt(t.size());
                for (NbtTag element : t.elements()) {
                    payload(out, element);
                }
            }
            case NbtTag.CompoundTag t -> {
                for (Map.Entry<String, NbtTag> entry : t.entries().entrySet()) {
                    out.writeByte(entry.getValue().id());
                    out.writeUTF(entry.getKey());
                    payload(out, entry.getValue());
                }
                out.writeByte(NbtTag.END);
            }
        }
    }
}
