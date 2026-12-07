package com.asdrucorp.intellip.presenter;

import static java.util.Objects.requireNonNull;
import com.asdrucorp.intellip.sound.Pcm;
import com.asdrucorp.intellip.sound.SoundOutput;
import com.asdrucorp.intellip.sound.Waveform;
import org.assertj.core.data.Offset;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class SoundPresenterTest {

    /** Hand-written fake player view: records what the presenter shows. */
    static final class FakeSoundView implements SoundView {
        Listener listener;
        String title;
        boolean loading;
        String error;
        Details details;
        Waveform waveform;
        boolean playable;
        String reason;
        double position;
        boolean playing;
        boolean looping;
        int volume;

        @Override
        public void setListener(Listener listener) {
            this.listener = listener;
        }

        @Override
        public void showLoading() {
            loading = true;
            error = null;
        }

        @Override
        public void showError(String message) {
            loading = false;
            error = message;
        }

        @Override
        public void showSound(Details details, Waveform waveform) {
            loading = false;
            this.details = details;
            this.waveform = waveform;
        }

        @Override
        public void setPlayable(boolean playable, String reason) {
            this.playable = playable;
            this.reason = reason;
        }

        @Override
        public void showPosition(double seconds) {
            position = seconds;
        }

        @Override
        public void showPlaying(boolean playing) {
            this.playing = playing;
        }

        @Override
        public void showLooping(boolean looping) {
            this.looping = looping;
        }

        @Override
        public void showVolume(int percent) {
            volume = percent;
        }

        @Override
        public void applyTheme(Theme theme) {
        }
    }

    /** A fake sound device: plays nothing, remembers what it was told. */
    static final class FakeOutput implements SoundOutput {
        final List<FakePlayback> opened = new ArrayList<>();
        boolean broken;

        @Override
        public Playback open(Pcm pcm) throws IOException {
            if (broken) {
                throw new IOException("no device");
            }
            FakePlayback playback = new FakePlayback(pcm);
            opened.add(playback);
            return playback;
        }

        FakePlayback last() {
            return opened.getLast();
        }
    }

    static final class FakePlayback implements SoundOutput.Playback {
        final Pcm pcm;
        Listener listener;
        boolean playing;
        long position;
        double volume = -1;
        boolean looping;
        boolean closed;

        FakePlayback(Pcm pcm) {
            this.pcm = pcm;
        }

        @Override
        public void setListener(Listener listener) {
            this.listener = listener;
        }

        @Override
        public void play() {
            playing = true;
        }

        @Override
        public void pause() {
            playing = false;
        }

        @Override
        public boolean playing() {
            return playing;
        }

        @Override
        public void seek(long frame) {
            position = frame;
        }

        @Override
        public long position() {
            return position;
        }

        @Override
        public void setVolume(double volume) {
            this.volume = volume;
        }

        @Override
        public void setLooping(boolean looping) {
            this.looping = looping;
        }

        @Override
        public void close() {
            playing = false;
            closed = true;
        }

        /** Plays to the end. */
        void end() {
            playing = false;
            position = pcm.frames();
            listener.ended();
        }
    }

    private final FakeSoundView view = new FakeSoundView();
    private final FakeOutput output = new FakeOutput();
    private final List<String> messages = new ArrayList<>();
    private final SoundPresenter presenter = new SoundPresenter(view, output, Runnable::run, Runnable::run,
            messages::add);

    static Path copy(String resource, Path file) throws IOException {
        try (InputStream in = SoundPresenterTest.class.getResourceAsStream("/sound/" + resource)) {
            Files.createDirectories(file.getParent());
            Files.write(file, requireNonNull(in, resource).readAllBytes());
        }
        return file;
    }

    @Test
    void openShowsTheSoundAndItsDetails(@TempDir Path dir) throws IOException {
        presenter.open(copy("beep.ogg", dir.resolve("beep.ogg")));

        assertThat(view.loading).isFalse();
        assertThat(view.error).isNull();
        assertThat(view.details.sampleRate()).isEqualTo(22050);
        assertThat(view.details.channels()).isEqualTo(1);
        assertThat(view.details.seconds()).isCloseTo(0.5, Offset.offset(0.01));
        assertThat(view.details.comments()).anyMatch(comment -> comment.equalsIgnoreCase("title=Beep"));
        assertThat(view.waveform.slices()).isPositive();
        assertThat(view.playable).isTrue();
        assertThat(view.volume).isEqualTo(100);
        assertThat(output.last().volume).isEqualTo(1.0);
    }

    @Test
    void playPausesAndPlaysAgainFromTheStartAfterTheEnd(@TempDir Path dir) throws IOException {
        presenter.open(copy("beep.ogg", dir.resolve("beep.ogg")));
        FakePlayback playback = output.last();

        view.listener.onPlayPause();
        assertThat(playback.playing).isTrue();
        assertThat(view.playing).isTrue();
        playback.listener.positionChanged(11025);
        assertThat(view.position).isEqualTo(0.5);

        view.listener.onPlayPause();
        assertThat(playback.playing).isFalse();
        assertThat(view.playing).isFalse();

        view.listener.onPlayPause();
        playback.end();
        assertThat(view.playing).isFalse();
        view.listener.onPlayPause();
        assertThat(playback.position).isZero();
        assertThat(playback.playing).isTrue();
    }

    @Test
    void seekStopLoopAndVolumeReachThePlayback(@TempDir Path dir) throws IOException {
        presenter.open(copy("beep.ogg", dir.resolve("beep.ogg")));
        FakePlayback playback = output.last();

        view.listener.onSeek(0.5);
        assertThat(playback.position).isEqualTo(Math.round(playback.pcm.frames() / 2.0));
        view.listener.onLoopChanged(true);
        assertThat(playback.looping).isTrue();
        assertThat(view.looping).isTrue();
        view.listener.onVolumeChanged(40);
        assertThat(playback.volume).isEqualTo(0.4);

        view.listener.onPlayPause();
        view.listener.onStop();
        assertThat(playback.playing).isFalse();
        assertThat(playback.position).isZero();
        assertThat(view.position).isZero();
    }

    @Test
    void brokenFileShowsAnError(@TempDir Path dir) throws IOException {
        Path broken = Files.writeString(dir.resolve("broken.ogg"), "not a sound");
        presenter.open(broken);

        assertThat(view.error).contains("broken.ogg").contains("not an Ogg file");
        assertThat(view.playable).isFalse();
        assertThat(output.opened).isEmpty();
    }

    @Test
    void withoutASoundDeviceTheWaveformStillShows(@TempDir Path dir) throws IOException {
        output.broken = true;
        presenter.open(copy("beep.ogg", dir.resolve("beep.ogg")));

        assertThat(view.waveform).isNotNull();
        assertThat(view.playable).isFalse();
        assertThat(view.reason).contains("no device");
        assertThat(messages).hasSize(1);
        view.listener.onPlayPause();
        assertThat(view.playing).isFalse();
    }

    @Test
    void fileChangedOnDiskIsReadAgain(@TempDir Path dir) throws IOException {
        Path sound = copy("beep.ogg", dir.resolve("beep.ogg"));
        presenter.open(sound);
        FakePlayback first = output.last();

        presenter.reloadIfChanged(sound);
        assertThat(output.opened).hasSize(1);

        copy("stereo.ogg", sound);
        Files.setLastModifiedTime(sound, FileTime.fromMillis(Files.getLastModifiedTime(sound).toMillis() + 5000));
        presenter.reloadIfChanged(sound);
        assertThat(first.closed).isTrue();
        assertThat(output.opened).hasSize(2);
        assertThat(view.details.channels()).isEqualTo(2);
    }

    @Test
    void disposeStopsPlaying(@TempDir Path dir) throws IOException {
        presenter.open(copy("beep.ogg", dir.resolve("beep.ogg")));
        view.listener.onPlayPause();
        presenter.dispose();
        assertThat(output.last().closed).isTrue();
    }
}
