package com.asdrucorp.intellip.project;

import java.io.IOException;
import java.nio.file.Path;

/** The operating system's file manager: its trash and its "show this file" window. */
public interface FileManager {

    /** Whether {@link #moveToTrash} works on this platform. */
    boolean supportsTrash();

    /** What the user calls the trash here, e.g. "Recycle Bin". */
    String trashName();

    /** Moves a file or folder to the trash. */
    void moveToTrash(Path path) throws IOException;

    /** Opens the system file manager with {@code path} selected (or its folder, where selecting is not supported). */
    void reveal(Path path) throws IOException;
}
