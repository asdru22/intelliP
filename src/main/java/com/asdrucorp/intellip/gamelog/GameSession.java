package com.asdrucorp.intellip.gamelog;

import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * What the log says about the running game: which world or server it is in, the version of its integrated server, and
 * whether the game has stopped. Fed every entry of one log, in order. Not thread-safe.
 */
public final class GameSession {

    /** Written when a world is loaded and saved, e.g. {@code Saving chunks for level 'ServerLevel[My World]'/...}. */
    private static final Pattern SERVER_LEVEL = Pattern.compile("ServerLevel\\[(.+?)]'");
    /** Written by older versions and dedicated servers when a world is loaded. */
    private static final Pattern PREPARING_LEVEL = Pattern.compile("^Preparing level \"(.+)\"");
    private static final Pattern CONNECTING = Pattern.compile("^Connecting to (\\S+?), \\d+$");
    private static final Pattern SERVER_VERSION = Pattern.compile("^Starting (?:integrated )?minecraft server version (.+)$");

    private String world;
    private String version;
    private boolean stopped;

    public void accept(LogEntry entry) {
        String message = entry.message();
        Matcher matcher;
        if ((matcher = SERVER_LEVEL.matcher(message)).find() || (matcher = PREPARING_LEVEL.matcher(message)).find()) {
            world = matcher.group(1);
        } else if ((matcher = CONNECTING.matcher(message)).find()) {
            world = matcher.group(1);
        } else if ((matcher = SERVER_VERSION.matcher(message)).find()) {
            version = matcher.group(1).trim();
        } else if (message.equals("Stopping server") || message.startsWith("Stopping singleplayer server")
                || message.equals("Disconnected from server")) {
            world = null;
        } else if (message.equals("Stopping!") || message.contains("Game crashed!")) {
            stopped = true;
            world = null;
        }
    }

    /** The world (its name as the game shows it) or server the player is in; empty on the title screen. */
    public Optional<String> world() {
        return Optional.ofNullable(world);
    }

    /** The game version of the integrated or dedicated server, once a world was opened. */
    public Optional<String> version() {
        return Optional.ofNullable(version);
    }

    /** Whether the log ends with the game stopping or crashing. */
    public boolean stopped() {
        return stopped;
    }

    public void reset() {
        world = null;
        version = null;
        stopped = false;
    }
}
