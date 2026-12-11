package com.asdrucorp.intellip.app;

import com.asdrucorp.intellip.project.FileManager;

import java.awt.Desktop;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;

/** {@link FileManager} backed by {@link Desktop}, with the platform's own file manager for "reveal". */
public class DesktopFileManager implements FileManager {

    private final String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);

    @Override
    public boolean supportsTrash() {
        return Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.MOVE_TO_TRASH);
    }

    @Override
    public String trashName() {
        return os.contains("win") ? "Recycle Bin" : "Trash";
    }

    @Override
    public void moveToTrash(Path path) throws IOException {
        if (!Desktop.getDesktop().moveToTrash(path.toFile())) {
            throw new IOException("the " + trashName() + " refused it");
        }
    }

    @Override
    public void reveal(Path path) throws IOException {
        Path target = path.toAbsolutePath().normalize();
        if (os.contains("win")) {
            new ProcessBuilder("explorer.exe", "/select,", target.toString()).start();
        } else if (os.contains("mac")) {
            new ProcessBuilder("open", "-R", target.toString()).start();
        } else {
            Path folder = Files.isDirectory(target) ? target : target.getParent();
            new ProcessBuilder("xdg-open", folder.toString()).start();
        }
    }
}
