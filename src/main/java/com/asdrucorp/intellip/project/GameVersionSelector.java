package com.asdrucorp.intellip.project;

/** Chooses which Minecraft version's grammar the IDE loads: the open project's. */
@FunctionalInterface
public interface GameVersionSelector {

    /**
     * Loads the grammar of {@code versionId} in the background, unless it is loaded or loading already.
     * {@code null} is the IDE's default ({@code intellip.minecraft.version}).
     */
    void select(String versionId);
}
