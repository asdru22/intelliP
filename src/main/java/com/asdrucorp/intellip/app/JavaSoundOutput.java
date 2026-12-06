package com.asdrucorp.intellip.app;

import com.asdrucorp.intellip.sound.Pcm;
import com.asdrucorp.intellip.sound.SoundOutput;

import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.Clip;
import javax.sound.sampled.FloatControl;
import javax.sound.sampled.LineEvent;
import javax.sound.sampled.LineUnavailableException;
import java.io.IOException;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

/**
 * Plays sounds through Java Sound: each sound is a {@link Clip} holding all of its samples. One shared daemon thread
 * reports the positions of the clips that play.
 */
public final class JavaSoundOutput implements SoundOutput {

    private static final long TICK_MILLIS = 30;

    private final ScheduledExecutorService ticker = Executors.newSingleThreadScheduledExecutor(task -> {
        Thread thread = new Thread(task, "sound-position");
        thread.setDaemon(true);
        return thread;
    });

    @Override
    public Playback open(Pcm pcm) throws IOException {
        AudioFormat format = new AudioFormat(pcm.sampleRate(), 16, pcm.channels(), true, false);
        short[] samples = pcm.samples();
        byte[] bytes = new byte[samples.length * 2];
        for (int i = 0; i < samples.length; i++) {
            bytes[2 * i] = (byte) samples[i];
            bytes[2 * i + 1] = (byte) (samples[i] >> 8);
        }
        try {
            Clip clip = AudioSystem.getClip();
            clip.open(format, bytes, 0, bytes.length);
            return new ClipPlayback(clip, pcm.frames());
        } catch (LineUnavailableException | IllegalArgumentException | SecurityException e) {
            throw new IOException(e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage(), e);
        }
    }

    private final class ClipPlayback implements Playback {
        private final Clip clip;
        private final long frames;
        private volatile Listener listener;
        private volatile boolean playing;
        private volatile boolean looping;
        /** STOP events still to come from {@link #pause}, which are no end of the sound. */
        private int stopsExpected;
        private ScheduledFuture<?> ticks;

        ClipPlayback(Clip clip, long frames) {
            this.clip = clip;
            this.frames = frames;
            clip.addLineListener(event -> {
                if (event.getType() == LineEvent.Type.STOP) {
                    stopped();
                }
            });
        }

        @Override
        public void setListener(Listener listener) {
            this.listener = listener;
        }

        @Override
        public synchronized void play() {
            if (playing) {
                return;
            }
            playing = true;
            if (clip.getFramePosition() >= frames) {
                clip.setFramePosition(0);
            }
            clip.start();
            ticks = ticker.scheduleAtFixedRate(this::tick, TICK_MILLIS, TICK_MILLIS, TimeUnit.MILLISECONDS);
        }

        @Override
        public synchronized void pause() {
            playing = false;
            stopTicks();
            if (clip.isRunning()) {
                stopsExpected++;
            }
            clip.stop();
        }

        @Override
        public boolean playing() {
            return playing;
        }

        @Override
        public void seek(long frame) {
            clip.setFramePosition((int) Math.clamp(frame, 0, frames));
        }

        @Override
        public long position() {
            return Math.min(clip.getFramePosition(), frames);
        }

        @Override
        public void setVolume(double volume) {
            if (!clip.isControlSupported(FloatControl.Type.MASTER_GAIN)) {
                return;
            }
            FloatControl gain = (FloatControl) clip.getControl(FloatControl.Type.MASTER_GAIN);
            float decibels = volume <= 0 ? gain.getMinimum() : (float) (20 * Math.log10(volume));
            gain.setValue(Math.clamp(decibels, gain.getMinimum(), gain.getMaximum()));
        }

        /**
         * Looping is done here, not with {@link Clip#loop}: that one reports positions past the end, and turning it off
         * while playing does not always stop at the end.
         */
        @Override
        public void setLooping(boolean looping) {
            this.looping = looping;
        }

        @Override
        public synchronized void close() {
            playing = false;
            stopTicks();
            clip.close();
        }

        private void tick() {
            Listener current = listener;
            if (current != null && playing) {
                current.positionChanged(position());
            }
        }

        /** The clip stopped: after {@link #pause}, or by itself at the end, where it starts over when looping. */
        private void stopped() {
            Listener current;
            synchronized (this) {
                if (stopsExpected > 0) {
                    stopsExpected--;
                    return;
                }
                if (!playing) {
                    return;
                }
                if (looping) {
                    clip.setFramePosition(0);
                    clip.start();
                    return;
                }
                playing = false;
                stopTicks();
                current = listener;
            }
            if (current != null) {
                current.ended();
            }
        }

        private void stopTicks() {
            if (ticks != null) {
                ticks.cancel(false);
                ticks = null;
            }
        }
    }
}
