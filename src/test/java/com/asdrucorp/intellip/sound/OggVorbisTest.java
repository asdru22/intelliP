package com.asdrucorp.intellip.sound;

import static java.util.Objects.requireNonNull;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Path;
import java.util.Arrays;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.data.Offset.offset;

class OggVorbisTest {

    private static byte[] resource(String name) throws IOException {
        try (InputStream in = OggVorbisTest.class.getResourceAsStream("/sound/" + name)) {
            return requireNonNull(in, name).readAllBytes();
        }
    }

    @Test
    void decodesMonoSineWithComments() throws IOException {
        SoundFile sound = OggVorbis.decode(resource("beep.ogg"));
        Pcm pcm = sound.pcm();

        assertThat(pcm.sampleRate()).isEqualTo(22050);
        assertThat(pcm.channels()).isEqualTo(1);
        assertThat(pcm.seconds()).isCloseTo(0.5, offset(0.01));
        assertThat(sound.vendor()).isNotEmpty();
        assertThat(sound.comments()).anyMatch(comment -> comment.equalsIgnoreCase("title=Beep"));
        // A sine at the generator's default amplitude (1/8): loud, never clipped.
        int peak = 0;
        for (short sample : pcm.samples()) {
            peak = Math.max(peak, Math.abs(sample));
        }
        assertThat(peak).isBetween(3000, 5000);
    }

    @Test
    void decodesStereo() throws IOException {
        Pcm pcm = OggVorbis.decode(resource("stereo.ogg")).pcm();
        assertThat(pcm.channels()).isEqualTo(2);
        assertThat(pcm.sampleRate()).isEqualTo(44100);
        assertThat(pcm.frames()).isCloseTo(11025, offset(64L));
    }

    @Test
    void rejectsWhatIsNoOggVorbis() throws IOException {
        assertThatThrownBy(() -> OggVorbis.decode(new byte[0])).hasMessageContaining("empty");
        assertThatThrownBy(() -> OggVorbis.decode("hello".getBytes())).hasMessageContaining("not an Ogg file");
        byte[] cut = Arrays.copyOf(resource("beep.ogg"), 200);
        assertThatThrownBy(() -> OggVorbis.decode(cut)).isInstanceOf(IOException.class);
    }

    @Test
    void knowsSoundFilesByExtension() {
        assertThat(OggVorbis.isSound(Path.of("assets/ns/sounds/a.OGG"))).isTrue();
        assertThat(OggVorbis.isSound(Path.of("a.png"))).isFalse();
    }

    @Test
    void waveformKeepsEachSlicesExtremes() {
        Pcm pcm = new Pcm(4, 2, new short[]{0, 0, 16384, -16384, 0, 0, -32768, 32767});
        Waveform waveform = Waveform.of(pcm, 2);
        assertThat(waveform.max()).containsExactly(0.5f, 32767 / 32768f);
        assertThat(waveform.min()).containsExactly(-0.5f, -1f);
        assertThat(Waveform.of(pcm, 100).slices()).isEqualTo(4);
        assertThat(Waveform.of(new Pcm(4, 1, new short[0]), 10)).isSameAs(Waveform.EMPTY);
    }
}
