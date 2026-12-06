package com.asdrucorp.intellip.minecraft;

import com.asdrucorp.intellip.language.LanguageSupport;

/**
 * Published when a new command grammar is active, e.g. after the data generator finished.
 *
 * @param version the Minecraft version id of the grammar ({@code 1.21.10}, {@code 26.3}), or null for the bundled one
 */
public record MinecraftDataChangedEvent(LanguageSupport languageSupport, String version) {

    public MinecraftDataChangedEvent(LanguageSupport languageSupport) {
        this(languageSupport, null);
    }
}
