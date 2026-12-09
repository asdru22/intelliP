package com.asdrucorp.intellip.presenter;

import com.asdrucorp.intellip.sound.OggVorbis;
import com.asdrucorp.intellip.sound.Pcm;
import com.asdrucorp.intellip.sound.SoundFile;
import com.asdrucorp.intellip.sound.SoundOutput;
import com.asdrucorp.intellip.sound.SoundOutput.Playback;
import com.asdrucorp.intellip.sound.Waveform;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;
import java.util.concurrent.Executor;

/**
 * Drives one sound tab ({@link SoundView}): decodes its {@code .ogg} file off the UI thread ({@link OggVorbis}), shows
 * its waveform and details, and plays it through {@link SoundOutput}. Sounds are never edited, so there is nothing to
 * save. Public methods and the view's gestures run on the UI thread.
 */
public final class SoundPresenter implements SoundView.Listener {

    /** What the editor area does for its sound tabs. */
    public interface Host {
        /** A problem for the status bar. */
        void showMessage(String message);
    }

    /** Makes the presenter of each sound tab. */
    @FunctionalInterface
    public interface Factory {
        /** No sound player: every sound tab is refused (text-only editors in tests). */
        Factory NONE = (view, host) -> {
            throw new IOException("sounds cannot be played");
        };

        /** Sounds decoded on {@code background}, played through {@code output}. */
        static Factory of(SoundOutput output, Executor background, UiExecutor ui) {
            return (view, host) -> new SoundPresenter(view, output, background, ui, host);
        }

        SoundPresenter create(SoundView view, Host host) throws IOException;
    }

    /** How many slices of time the waveform has; the view draws them at whatever width it has. */
    static final int WAVEFORM_SLICES = 4096;

    private final SoundView view;
    private final SoundOutput output;
    private final Executor background;
    private final UiExecutor ui;
    private final Host host;

    private Playback playback;
    private Pcm pcm;
    /** Size and modification time of the file as read, to notice when it changes on disk. */
    private Stamp stamp;
    /** Counts {@link #open} calls, so a slow decode of an older one is dropped. */
    private final Latest loads = new Latest();
    private boolean disposed;
    private boolean looping;
    private int volume = 100;

    public SoundPresenter(SoundView view, SoundOutput output, Executor background, UiExecutor ui, Host host) {
        this.view = view;
        this.output = output;
        this.background = background;
        this.ui = ui;
        this.host = host;
        view.setListener(this);
        view.showVolume(volume);
        view.showLooping(looping);
    }

    private record Stamp(long size, long modified) {
        static Stamp of(Path file) {
            try {
                return new Stamp(Files.size(file), Files.getLastModifiedTime(file).toMillis());
            } catch (IOException e) {
                return null;
            }
        }
    }

    /** Reads {@code file} (off the UI thread) and shows it; what played before stops. */
    public void open(Path file) {
        int current = loads.next();
        stamp = Stamp.of(file);
        closePlayback();
        pcm = null;
        view.showLoading();
        view.setPlayable(false, null);
        view.showPlaying(false);
        background.execute(() -> {
            SoundFile sound;
            try {
                sound = OggVorbis.read(file);
            } catch (IOException | RuntimeException e) {
                String message = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
                ui.execute(() -> {
                    if (loads.isCurrent(current) && !disposed) {
                        view.showError("Cannot play " + file.getFileName() + ": " + message);
                    }
                });
                return;
            }
            Waveform waveform = Waveform.of(sound.pcm(), WAVEFORM_SLICES);
            Playback opened = null;
            String problem = null;
            try {
                opened = output.open(sound.pcm());
            } catch (IOException | RuntimeException e) {
                problem = "No sound output: " + e.getMessage();
            }
            Playback ready = opened;
            String reason = problem;
            ui.execute(() -> loaded(current, sound, waveform, ready, reason));
        });
    }

    private void loaded(int current, SoundFile sound, Waveform waveform, Playback opened, String problem) {
        if (!loads.isCurrent(current) || disposed) {
            if (opened != null) {
                opened.close();
            }
            return;
        }
        pcm = sound.pcm();
        playback = opened;
        Pcm audio = sound.pcm();
        view.showSound(new SoundView.Details(audio.sampleRate(), audio.channels(), audio.seconds(), sound.bytes(),
                sound.vendor(), sound.comments()), waveform);
        view.showPosition(0);
        view.showPlaying(false);
        view.setPlayable(opened != null, problem);
        if (opened == null) {
            host.showMessage(problem);
            return;
        }
        opened.setVolume(volume / 100.0);
        opened.setLooping(looping);
        opened.setListener(new Playback.Listener() {
            @Override
            public void positionChanged(long frame) {
                ui.execute(() -> {
                    if (playback == opened) {
                        view.showPosition((double) frame / audio.sampleRate());
                    }
                });
            }

            @Override
            public void ended() {
                ui.execute(() -> {
                    if (playback == opened) {
                        view.showPosition(audio.seconds());
                        view.showPlaying(false);
                    }
                });
            }
        });
    }

    /** Reads the file again if it changed on disk since it was read (re-exported from an audio editor, say). */
    public void reloadIfChanged(Path file) {
        if (!Objects.equals(stamp, Stamp.of(file))) {
            open(file);
        }
    }

    /** Stops playing and frees the sound device; the tab is closing. */
    public void dispose() {
        disposed = true;
        closePlayback();
    }

    private void closePlayback() {
        if (playback != null) {
            Playback old = playback;
            playback = null;
            old.close();
        }
    }

    @Override
    public void onPlayPause() {
        if (playback == null) {
            return;
        }
        if (playback.playing()) {
            playback.pause();
            view.showPlaying(false);
            return;
        }
        if (playback.position() >= pcm.frames()) {
            playback.seek(0);
            view.showPosition(0);
        }
        playback.play();
        view.showPlaying(true);
    }

    @Override
    public void onStop() {
        if (playback == null) {
            return;
        }
        playback.pause();
        playback.seek(0);
        view.showPlaying(false);
        view.showPosition(0);
    }

    @Override
    public void onSeek(double fraction) {
        if (playback == null) {
            return;
        }
        long frame = Math.round(Math.clamp(fraction, 0, 1) * pcm.frames());
        playback.seek(frame);
        view.showPosition((double) frame / pcm.sampleRate());
    }

    @Override
    public void onVolumeChanged(int percent) {
        volume = Math.clamp(percent, 0, 100);
        if (playback != null) {
            playback.setVolume(volume / 100.0);
        }
    }

    @Override
    public void onLoopChanged(boolean loop) {
        looping = loop;
        if (playback != null) {
            playback.setLooping(loop);
        }
        view.showLooping(loop);
    }
}
