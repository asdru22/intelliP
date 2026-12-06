package com.asdrucorp.intellip.sound;

/**
 * Decoded audio: signed 16-bit samples, channels interleaved (left, right, left …). Never mutate {@link #samples}.
 *
 * @param sampleRate frames per second
 * @param channels   1 (mono, what Minecraft wants for positional sounds) or more
 */
public record Pcm(int sampleRate, int channels, short[] samples) {

    public Pcm {
        if (sampleRate <= 0 || channels <= 0) {
            throw new IllegalArgumentException("bad format: " + sampleRate + " Hz, " + channels + " channels");
        }
        if (samples.length % channels != 0) {
            throw new IllegalArgumentException("samples do not fill whole frames");
        }
    }

    /** Samples per channel. */
    public long frames() {
        return samples.length / channels;
    }

    public double seconds() {
        return (double) frames() / sampleRate;
    }
}
