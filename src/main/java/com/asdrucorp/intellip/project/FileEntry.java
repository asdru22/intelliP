package com.asdrucorp.intellip.project;

import java.nio.file.Path;
import java.util.Objects;

/** One file or folder shown in the project tree. */
public record FileEntry(Path path, boolean directory) {

    public FileEntry {
        Objects.requireNonNull(path, "path");
    }

    public String name() {
        Path name = path.getFileName();
        return name == null ? path.toString() : name.toString();
    }
}
