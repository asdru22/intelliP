package com.asdrucorp.intellip.project;

import java.nio.file.Path;
import java.util.Optional;

/**
 * What a project remembers about itself, in {@code <project>/.intellip/project.json}.
 *
 * @param minecraftVersion the version whose grammar the IDE loads for this project (e.g. {@code 26.4-pre2}), or
 *                         {@code null} for the IDE's default ({@code intellip.minecraft.version})
 * @param testWorld        the world the project's packs are linked into, or {@code null} for none
 */
public record ProjectSettings(String minecraftVersion, Path testWorld) {

    public static final ProjectSettings NONE = new ProjectSettings(null, null);

    public ProjectSettings {
        minecraftVersion = minecraftVersion == null || minecraftVersion.isBlank() ? null : minecraftVersion.strip();
    }

    public Optional<String> version() {
        return Optional.ofNullable(minecraftVersion);
    }

    public Optional<Path> world() {
        return Optional.ofNullable(testWorld);
    }

    public ProjectSettings withMinecraftVersion(String version) {
        return new ProjectSettings(version, testWorld);
    }

    public ProjectSettings withTestWorld(Path world) {
        return new ProjectSettings(minecraftVersion, world);
    }
}
