package com.asdrucorp.intellip.language.sounds;

import java.nio.file.Path;
import java.util.Optional;

/**
 * A resource pack's sound definitions, {@code assets/<namespace>/sounds.json}.
 *
 * @param file      the file
 * @param namespace the folder it is in, which is the namespace of its events
 */
public record SoundsFile(Path file, String namespace) {

    public static final String FILE_NAME = "sounds.json";

    /** The sound definitions {@code file} is, if it is {@code assets/<namespace>/sounds.json}. */
    public static Optional<SoundsFile> of(Path file) {
        if (file == null || file.getFileName() == null || !file.getFileName().toString().equals(FILE_NAME)) {
            return Optional.empty();
        }
        Path namespace = file.getParent();
        Path assets = namespace == null ? null : namespace.getParent();
        if (assets == null || assets.getFileName() == null || !assets.getFileName().toString().equals("assets")) {
            return Optional.empty();
        }
        return Optional.of(new SoundsFile(file, namespace.getFileName().toString()));
    }

    /** {@code namespace:name} of one of its events. */
    public String id(String event) {
        return namespace + ":" + event;
    }
}
