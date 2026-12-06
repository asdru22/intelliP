package com.asdrucorp.intellip.gamelog;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.List;

/**
 * The key bindings needed to drive the game from the keyboard, read from {@code <game dir>/options.txt}
 * ({@code name:value} lines). Keys are the game's own names, e.g. {@code key.keyboard.t}; every binding can be changed
 * in the game's Controls screen.
 *
 * @param chatKey                opens the chat ({@code key_key.chat})
 * @param debugModifierKey       held for debug shortcuts ({@code key_key.debug.modifier}, 1.21.9+; F3 before)
 * @param reloadResourcePacksKey pressed with the debug modifier to reload resource packs ({@code key_key.debug.reloadResourcePacks})
 */
public record GameOptions(String chatKey, String debugModifierKey, String reloadResourcePacksKey) {

    /** The game's defaults, used for bindings the file does not have. */
    public static final GameOptions DEFAULTS = new GameOptions("key.keyboard.t", "key.keyboard.f3", "key.keyboard.t");

    /** Reads the options of a game directory; the defaults when the game has not written the file yet. */
    public static GameOptions read(Path gameDirectory) throws IOException {
        try {
            return parse(Files.readAllLines(gameDirectory.resolve("options.txt"), StandardCharsets.UTF_8));
        } catch (NoSuchFileException e) {
            return DEFAULTS;
        }
    }

    public static GameOptions parse(List<String> lines) {
        String chat = DEFAULTS.chatKey;
        String modifier = DEFAULTS.debugModifierKey;
        String reload = DEFAULTS.reloadResourcePacksKey;
        for (String line : lines) {
            int colon = line.indexOf(':');
            if (colon < 0) {
                continue;
            }
            String value = line.substring(colon + 1).strip();
            switch (line.substring(0, colon).strip()) {
                case "key_key.chat" -> chat = key(value, chat);
                case "key_key.debug.modifier" -> modifier = key(value, modifier);
                case "key_key.debug.reloadResourcePacks" -> reload = key(value, reload);
                default -> { }
            }
        }
        return new GameOptions(chat, modifier, reload);
    }

    /** Unbound keys ({@code key.keyboard.unknown}) and mouse buttons cannot be pressed for the user. */
    private static String key(String value, String fallback) {
        return value.startsWith("key.keyboard.") && !value.equals("key.keyboard.unknown") ? value : fallback;
    }
}
