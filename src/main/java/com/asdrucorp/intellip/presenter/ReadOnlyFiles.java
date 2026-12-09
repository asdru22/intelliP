package com.asdrucorp.intellip.presenter;

import java.nio.file.Path;

/**
 * Which files open read-only: their editor takes no typing and they are never saved. In the IDE these are the files
 * below the Minecraft cache (vanilla files read out of the game's jars).
 *
 * @param folder files below it are read-only; null: none is
 */
public record ReadOnlyFiles(Path folder) {
    /** Every file may be edited. */
    public static final ReadOnlyFiles NONE = new ReadOnlyFiles(null);

    public ReadOnlyFiles {
        folder = folder == null ? null : folder.toAbsolutePath().normalize();
    }

    public boolean test(Path file) {
        return folder != null && file.toAbsolutePath().normalize().startsWith(folder);
    }
}
