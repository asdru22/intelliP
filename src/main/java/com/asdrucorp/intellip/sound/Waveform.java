package com.asdrucorp.intellip.sound;

/**
 * The outline of a sound for drawing: for each of {@code min.length} equal slices of time, the lowest and highest sample
 * of every channel in it, from -1 to 1.
 */
public record Waveform(float[] min, float[] max) {

    /** No slices: nothing to draw. */
    public static final Waveform EMPTY = new Waveform(new float[0], new float[0]);

    public Waveform {
        if (min.length != max.length) {
            throw new IllegalArgumentException("min and max differ in length");
        }
    }

    /** The outline of {@code pcm} in {@code slices} slices (fewer when the sound has fewer frames). */
    public static Waveform of(Pcm pcm, int slices) {
        long frames = pcm.frames();
        int count = (int) Math.min(slices, frames);
        if (count <= 0) {
            return EMPTY;
        }
        float[] min = new float[count];
        float[] max = new float[count];
        short[] samples = pcm.samples();
        int channels = pcm.channels();
        for (int slice = 0; slice < count; slice++) {
            long from = frames * slice / count;
            long to = frames * (slice + 1) / count;
            int low = Short.MAX_VALUE;
            int high = Short.MIN_VALUE;
            for (long frame = from; frame < to; frame++) {
                int base = (int) (frame * channels);
                for (int channel = 0; channel < channels; channel++) {
                    int sample = samples[base + channel];
                    low = Math.min(low, sample);
                    high = Math.max(high, sample);
                }
            }
            min[slice] = low / 32768f;
            max[slice] = high / 32768f;
        }
        return new Waveform(min, max);
    }

    public int slices() {
        return min.length;
    }
}
