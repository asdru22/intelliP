package com.asdrucorp.intellip.project;

import java.nio.file.Path;
import java.util.Objects;
import java.util.Optional;

/**
 * Everything needed to create a project. The project root is the repository root; it holds the data pack in
 * {@code datapack/} and, optionally, the resource pack in {@code resourcepack/}.
 *
 * @param root             project folder (and git repository root) to create
 * @param name             project name, also used as the link name in the world and resource pack folders
 * @param namespace        the pack namespace, e.g. {@code graph_thing}
 * @param description      {@code pack.mcmeta} description
 * @param minecraftVersion target version id, e.g. {@code 26.3}
 * @param formats          pack formats of {@code minecraftVersion}
 * @param testWorld        world folder to link the packs into, or {@code null} for none
 */
public record ProjectSpec(Path root, String name, String namespace, String description, String minecraftVersion,
                          PackFormats formats, boolean resourcePack, boolean git, Path testWorld) {

    public ProjectSpec {
        Objects.requireNonNull(root, "root");
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(namespace, "namespace");
        Objects.requireNonNull(description, "description");
        Objects.requireNonNull(minecraftVersion, "minecraftVersion");
        Objects.requireNonNull(formats, "formats");
    }

    public Path datapackDir() {
        return root.resolve("datapack");
    }

    public Path resourcepackDir() {
        return root.resolve("resourcepack");
    }

    public Optional<Path> world() {
        return Optional.ofNullable(testWorld);
    }
}
