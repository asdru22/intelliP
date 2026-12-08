package com.asdrucorp.intellip.minecraft;

import com.asdrucorp.intellip.language.Languages;

/**
 * Published when a new command grammar is active, e.g. after the data generator finished.
 *
 * @param languages the languages of that version, without a project
 * @param version   the Minecraft version id of the grammar ({@code 1.21.10}, {@code 26.3}), or null for the bundled one
 */
public record MinecraftDataChangedEvent(Languages languages, String version) {

    public MinecraftDataChangedEvent(Languages languages) {
        this(languages, null);
    }
}
