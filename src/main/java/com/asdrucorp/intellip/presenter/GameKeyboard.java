package com.asdrucorp.intellip.presenter;

import java.time.Duration;
import java.util.List;

/**
 * Types into the running Minecraft client, the way the user would, for actions vanilla only offers as keys: {@code /reload}
 * through the chat, F3+T. The game is driven through its window, whatever launcher started it; nothing is loaded into it.
 * Implemented in {@code app/} with the platform's window API.
 */
public interface GameKeyboard {

    /** A port for platforms where the IDE cannot reach the game's window. */
    GameKeyboard UNSUPPORTED = new GameKeyboard() {
        @Override
        public boolean supported() {
            return false;
        }

        @Override
        public boolean play(List<Stroke> strokes) {
            return false;
        }
    };

    /** One step of what to type. Keys use the game's own names, as in {@code options.txt}: {@code key.keyboard.t}. */
    sealed interface Stroke {
        /** Presses and releases a key. */
        record Press(String key) implements Stroke {
        }

        /** Presses {@code key} while {@code modifier} is held, like F3+T. */
        record Chord(String modifier, String key) implements Stroke {
        }

        /** Types text into the focused text field, e.g. the chat. */
        record Type(String text) implements Stroke {
        }

        /** Gives the game time to react, e.g. to open the chat on its next tick. */
        record Wait(Duration duration) implements Stroke {
        }

        /**
         * Closes whatever screen is open (pause menu, inventory, options) so the game is in play, by pressing Escape
         * until the game holds the mouse. Escape alone cannot tell: with no screen open it opens the pause menu.
         */
        record LeaveScreens() implements Stroke {
        }

        /** Opens the pause menu again (Escape) if {@link LeaveScreens} had to close a screen. */
        record RestorePause() implements Stroke {
        }
    }

    /** Whether this platform can reach the game's window at all. */
    boolean supported();

    /**
     * Brings the game's window to the front, plays the strokes, and gives the focus back to the window that had it.
     * Blocks while it types; never call it on the UI thread.
     *
     * @return false when no game window is open
     */
    boolean play(List<Stroke> strokes);
}
