package com.asdrucorp.intellip.structure;

import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Where block states, models and textures are read from, by their path in a resource pack
 * ({@code assets/minecraft/models/block/stone.json}): the project's resource packs first, then the game's client jar.
 * Closing it closes the jar.
 */
public interface AssetSource extends Closeable {

    /** Nothing at all: every block shows as missing. */
    AssetSource NONE = path -> null;

    /** The bytes of {@code path}, or null when there is no such file. */
    byte[] read(String path) throws IOException;

    @Override
    default void close() throws IOException {
    }

    /** Files below resource pack folders (each holding {@code assets/}), the first that has a file wins. */
    static AssetSource folders(List<Path> packs) {
        List<Path> roots = List.copyOf(packs);
        return path -> {
            for (Path pack : roots) {
                Path file = pack.resolve(path).normalize();
                if (file.startsWith(pack) && Files.isRegularFile(file)) {
                    return Files.readAllBytes(file);
                }
            }
            return null;
        };
    }

    /** Entries of a jar (the client jar's {@code assets/}), held open until closed. */
    static AssetSource jar(Path jar) throws IOException {
        ZipFile zip = new ZipFile(jar.toFile());
        return new AssetSource() {
            @Override
            public byte[] read(String path) throws IOException {
                ZipEntry entry = zip.getEntry(path);
                if (entry == null || entry.isDirectory()) {
                    return null;
                }
                try (InputStream in = zip.getInputStream(entry)) {
                    return in.readAllBytes();
                }
            }

            @Override
            public void close() throws IOException {
                zip.close();
            }
        };
    }

    /** Asks each source in turn; closing closes all of them. */
    static AssetSource chain(List<AssetSource> sources) {
        List<AssetSource> all = new ArrayList<>(sources);
        return new AssetSource() {
            @Override
            public byte[] read(String path) throws IOException {
                for (AssetSource source : all) {
                    byte[] bytes = source.read(path);
                    if (bytes != null) {
                        return bytes;
                    }
                }
                return null;
            }

            @Override
            public void close() throws IOException {
                IOException failure = null;
                for (AssetSource source : all) {
                    try {
                        source.close();
                    } catch (IOException e) {
                        failure = e;
                    }
                }
                if (failure != null) {
                    throw failure;
                }
            }
        };
    }

    /** For tests: the given files by path. */
    static AssetSource of(Map<String, byte[]> files) {
        Map<String, byte[]> copy = Map.copyOf(files);
        return copy::get;
    }
}
