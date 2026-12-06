package com.asdrucorp.intellip.sound;

import java.util.List;

/**
 * A decoded sound file.
 *
 * @param pcm      its audio
 * @param vendor   the encoder that wrote it (Vorbis vendor string), or empty
 * @param comments its {@code NAME=value} comments (title, artist …), in file order
 * @param bytes    the size of the file
 */
public record SoundFile(Pcm pcm, String vendor, List<String> comments, long bytes) {

    public SoundFile {
        vendor = vendor == null ? "" : vendor;
        comments = List.copyOf(comments);
    }
}
