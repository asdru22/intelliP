package com.asdrucorp.intellip.gamelog;

/**
 * What the console can show or hide, like the level toggles of the Minecraft launcher's log window. Chat (the output of
 * {@code tellraw}, {@code say} and command feedback) has its own category because it is what a data pack prints.
 */
public enum LogCategory {
    CHAT, INFO, WARN, ERROR, DEBUG
}
