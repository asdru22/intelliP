package com.asdrucorp.intellip.project;

import java.nio.file.Path;

/** A world save folder: the folder that holds {@code level.dat}. */
public record MinecraftWorld(String name, Path directory) {

    @Override
    public String toString() {
        return name;
    }
}
