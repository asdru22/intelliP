package com.asdrucorp.intellip.sound;

import com.jcraft.jogg.Packet;
import com.jcraft.jogg.Page;
import com.jcraft.jogg.StreamState;
import com.jcraft.jogg.SyncState;
import com.jcraft.jorbis.Block;
import com.jcraft.jorbis.Comment;
import com.jcraft.jorbis.DspState;
import com.jcraft.jorbis.Info;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * Decodes Ogg Vorbis files, the format of Minecraft's sounds, into 16-bit PCM (JOrbis). Only the first logical stream is
 * read; a chained file plays its first part.
 */
public final class OggVorbis {

    /** Larger files are not opened: the whole sound is decoded into memory. */
    public static final long MAX_FILE_BYTES = 32L * 1024 * 1024;
    /** At most this many samples are decoded (~12 minutes of 48 kHz stereo, 128 MB). */
    static final int MAX_SAMPLES = 1 << 26;
    private static final int CHUNK = 4096;

    private OggVorbis() {
    }

    public static boolean isSound(Path file) {
        Path name = file.getFileName();
        return name != null && name.toString().toLowerCase(Locale.ROOT).endsWith(".ogg");
    }

    public static SoundFile read(Path file) throws IOException {
        if (Files.size(file) > MAX_FILE_BYTES) {
            throw new IOException("the file is larger than " + MAX_FILE_BYTES / (1024 * 1024) + " MB");
        }
        return decode(Files.readAllBytes(file));
    }

    public static SoundFile decode(byte[] data) throws IOException {
        if (data.length == 0) {
            throw new IOException("the file is empty");
        }
        SyncState sync = new SyncState();
        StreamState stream = new StreamState();
        Page page = new Page();
        Packet packet = new Packet();
        Info info = new Info();
        Comment comment = new Comment();
        DspState dsp = new DspState();
        Block block = new Block(dsp);
        Input input = new Input(data, sync);
        sync.init();
        info.init();
        comment.init();
        try {
            input.feed();
            if (sync.pageout(page) != 1) {
                throw new IOException("not an Ogg file");
            }
            stream.init(page.serialno());
            if (stream.pagein(page) < 0 || stream.packetout(packet) != 1
                    || info.synthesis_headerin(comment, packet) < 0) {
                throw new IOException("not an Ogg Vorbis file");
            }
            readHeaders(input, sync, stream, page, packet, info, comment);
            if (info.channels <= 0 || info.rate <= 0) {
                throw new IOException("bad Vorbis header");
            }
            dsp.synthesis_init(info);
            block.init(dsp);
            short[] samples = decodeAudio(input, sync, stream, page, packet, info, dsp, block);
            return new SoundFile(new Pcm(info.rate, info.channels, samples), vendor(comment), comments(comment),
                    data.length);
        } catch (RuntimeException e) {
            // JOrbis reports broken streams with index and null pointer exceptions.
            throw new IOException("broken Ogg Vorbis data", e);
        } finally {
            stream.clear();
            block.clear();
            dsp.clear();
            info.clear();
            sync.clear();
        }
    }

    /** Reads the comment and setup headers, the two packets after the identification header. */
    private static void readHeaders(Input input, SyncState sync, StreamState stream, Page page, Packet packet,
                                    Info info, Comment comment) throws IOException {
        int headers = 0;
        while (headers < 2) {
            int result = sync.pageout(page);
            if (result == 1) {
                stream.pagein(page);
                while (headers < 2) {
                    result = stream.packetout(packet);
                    if (result == 0) {
                        break;
                    }
                    if (result < 0 || info.synthesis_headerin(comment, packet) < 0) {
                        throw new IOException("broken Vorbis header");
                    }
                    headers++;
                }
            } else if (result == 0 && !input.feed()) {
                throw new IOException("the file ends inside the Vorbis headers");
            }
        }
    }

    private static short[] decodeAudio(Input input, SyncState sync, StreamState stream, Page page, Packet packet,
                                       Info info, DspState dsp, Block block) throws IOException {
        int channels = info.channels;
        float[][][] pcmOut = new float[1][][];
        int[] offsets = new int[channels];
        short[] out = new short[CHUNK * channels];
        int size = 0;
        long granule = -1;
        boolean end = false;
        while (!end) {
            int result = sync.pageout(page);
            if (result == 0) {
                end = !input.feed();
                continue;
            }
            if (result < 0) {
                continue; // a gap in the data: carry on after it
            }
            if (stream.pagein(page) < 0) {
                continue; // a page of another stream
            }
            if (page.granulepos() >= 0) {
                granule = page.granulepos();
            }
            while ((result = stream.packetout(packet)) != 0) {
                if (result < 0) {
                    continue;
                }
                if (block.synthesis(packet) == 0) {
                    dsp.synthesis_blockin(block);
                }
                int count;
                while ((count = dsp.synthesis_pcmout(pcmOut, offsets)) > 0) {
                    int needed = size + count * channels;
                    if (needed > MAX_SAMPLES) {
                        throw new IOException("the sound is too long to open");
                    }
                    if (needed > out.length) {
                        out = Arrays.copyOf(out, Math.min(MAX_SAMPLES, Math.max(needed, out.length * 2)));
                    }
                    float[][] pcm = pcmOut[0];
                    for (int i = 0; i < count; i++) {
                        for (int channel = 0; channel < channels; channel++) {
                            int value = Math.round(pcm[channel][offsets[channel] + i] * 32767f);
                            out[size++] = (short) Math.clamp(value, Short.MIN_VALUE, Short.MAX_VALUE);
                        }
                    }
                    dsp.synthesis_read(count);
                }
            }
            if (page.eos() != 0) {
                end = true;
            }
        }
        // The last packet decodes to whole blocks; the last page's granule position says where the sound really ends.
        if (granule >= 0 && granule * channels < size) {
            size = (int) (granule * channels);
        }
        return Arrays.copyOf(out, size);
    }

    private static String vendor(Comment comment) {
        return comment.vendor == null ? "" : text(comment.vendor, comment.vendor.length);
    }

    private static List<String> comments(Comment comment) {
        List<String> comments = new ArrayList<>();
        for (int i = 0; i < comment.comments; i++) {
            byte[] bytes = comment.user_comments[i];
            if (bytes != null) {
                comments.add(text(bytes, comment.comment_lengths[i]));
            }
        }
        return comments;
    }

    /** JOrbis keeps a trailing zero byte after each string. */
    private static String text(byte[] bytes, int length) {
        int end = Math.min(length, bytes.length);
        while (end > 0 && bytes[end - 1] == 0) {
            end--;
        }
        return new String(bytes, 0, end, StandardCharsets.UTF_8);
    }

    /** Hands the file to the Ogg sync layer a chunk at a time. */
    private static final class Input {
        private final byte[] data;
        private final SyncState sync;
        private int position;

        Input(byte[] data, SyncState sync) {
            this.data = data;
            this.sync = sync;
        }

        /** Feeds the next chunk; false when the file is used up. */
        boolean feed() {
            int length = Math.min(CHUNK, data.length - position);
            if (length <= 0) {
                return false;
            }
            int index = sync.buffer(length);
            System.arraycopy(data, position, sync.data, index, length);
            sync.wrote(length);
            position += length;
            return true;
        }
    }
}
