package com.asdrucorp.intellip.project;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * Finds worlds in a Minecraft game directory and derives the folders packs are linked into. Works for the
 * vanilla launcher and for launchers with instances (Prism, MultiMC …): the game directory is always the
 * folder that contains {@code saves/}, next to {@code resourcepacks/}.
 */
public final class MinecraftWorlds {

    private final Path gameDirectory;

    public MinecraftWorlds(Path gameDirectory) {
        this.gameDirectory = gameDirectory;
    }

    public Path gameDirectory() {
        return gameDirectory;
    }

    /** Worlds in {@code <game dir>/saves}, most recently played first. Empty if there is no such folder. */
    public List<MinecraftWorld> list() {
        Path saves = gameDirectory.resolve("saves");
        if (!Files.isDirectory(saves)) {
            return List.of();
        }
        try (Stream<Path> dirs = Files.list(saves)) {
            return dirs.filter(MinecraftWorlds::isWorld)
                    .sorted(Comparator.comparing(MinecraftWorlds::lastPlayed).reversed())
                    .map(dir -> new MinecraftWorld(dir.getFileName().toString(), dir))
                    .toList();
        } catch (IOException e) {
            return List.of();
        }
    }

    public static boolean isWorld(Path directory) {
        return Files.isRegularFile(directory.resolve("level.dat"));
    }

    /** The game directory a world belongs to, if the world sits in a {@code saves} folder. */
    public static Optional<Path> gameDirectoryOf(Path world) {
        Path saves = world.toAbsolutePath().normalize().getParent();
        if (saves == null || saves.getFileName() == null || !saves.getFileName().toString().equals("saves")) {
            return Optional.empty();
        }
        return Optional.ofNullable(saves.getParent());
    }

    public static Path datapacksDirectory(Path world) {
        return world.resolve("datapacks");
    }

    /** The {@code resourcepacks} folder of the game directory that owns {@code world}. */
    public static Optional<Path> resourcepacksDirectory(Path world) {
        return gameDirectoryOf(world).map(dir -> dir.resolve("resourcepacks"));
    }

    /** Where the vanilla launcher keeps the game directory on this OS. */
    public static Path defaultGameDirectory() {
        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        Path home = Path.of(System.getProperty("user.home"));
        if (os.contains("win")) {
            String appData = System.getenv("APPDATA");
            return (appData == null ? home.resolve("AppData").resolve("Roaming") : Path.of(appData)).resolve(".minecraft");
        }
        if (os.contains("mac")) {
            return home.resolve("Library").resolve("Application Support").resolve("minecraft");
        }
        return home.resolve(".minecraft");
    }

    private static FileTime lastPlayed(Path world) {
        try {
            return Files.getLastModifiedTime(world.resolve("level.dat"));
        } catch (IOException e) {
            return FileTime.fromMillis(0);
        }
    }
}
