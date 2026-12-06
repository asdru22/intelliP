package com.asdrucorp.intellip.minecraft;

/** Published when another Minecraft version's grammar is active: its vanilla packs, to browse. */
public record VanillaFilesChangedEvent(VanillaFiles files) {
}
