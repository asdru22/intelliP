package com.asdrucorp.intellip.sound;

import java.io.IOException;

/** Plays decoded sounds on the computer's speakers. A port, so {@code sound/} stays free of Java Sound. */
public interface SoundOutput {

    /** Prepares {@code pcm} for playing, stopped at its start. */
    Playback open(Pcm pcm) throws IOException;

    /** One prepared sound. Its methods may be called from any thread. */
    interface Playback extends AutoCloseable {

        /** Hears about progress. Called on a thread of the output's own, never the caller's. */
        interface Listener {
            /** While playing, a few dozen times a second: the frame being played. */
            void positionChanged(long frame);

            /** Playing reached the end (never while looping); the position stays at the end. */
            void ended();
        }

        void setListener(Listener listener);

        /** Plays from the current position. */
        void play();

        /** Stops, keeping the position. */
        void pause();

        boolean playing();

        /** Moves to {@code frame}; keeps playing if it was. */
        void seek(long frame);

        long position();

        /** From 0 (silent) to 1 (as recorded). */
        void setVolume(double volume);

        /** Starts again from the beginning on reaching the end. */
        void setLooping(boolean looping);

        /** Stops and frees the sound device. */
        @Override
        void close();
    }
}
