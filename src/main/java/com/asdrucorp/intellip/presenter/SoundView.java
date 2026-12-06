package com.asdrucorp.intellip.presenter;

import com.asdrucorp.intellip.sound.Waveform;

import java.util.List;

/**
 * A passive sound player for one {@code .ogg} file: its waveform with a playhead, play/pause, stop, loop and volume,
 * and what the file holds. It shows what it is told and reports the user's gestures.
 */
public interface SoundView extends TabView {

    /**
     * What the file holds.
     *
     * @param seconds  its length
     * @param bytes    the file's size
     * @param vendor   the encoder that wrote it, or empty
     * @param comments its {@code NAME=value} comments
     */
    record Details(int sampleRate, int channels, double seconds, long bytes, String vendor, List<String> comments) {
    }

    interface Listener {
        /** Play, or pause while playing (the button, Space). */
        void onPlayPause();

        /** Stop and go back to the start. */
        void onStop();

        /** The user clicked or dragged on the waveform: {@code fraction} of the way through, 0 to 1. */
        void onSeek(double fraction);

        /** From 0 to 100. */
        void onVolumeChanged(int percent);

        void onLoopChanged(boolean loop);
    }

    void setListener(Listener listener);

    /** The file is being read: nothing to play yet. */
    void showLoading();

    /** The file could not be read; {@code message} says why. */
    void showError(String message);

    /** The file is read: shows its waveform and details, the playhead at the start. */
    void showSound(Details details, Waveform waveform);

    /** Whether the play controls work; false when there is no sound device ({@code reason} says why, else null). */
    void setPlayable(boolean playable, String reason);

    /** Moves the playhead: {@code seconds} into the sound. */
    void showPosition(double seconds);

    void showPlaying(boolean playing);

    void showLooping(boolean looping);

    void showVolume(int percent);
}
