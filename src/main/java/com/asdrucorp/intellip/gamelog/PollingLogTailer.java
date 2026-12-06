package com.asdrucorp.intellip.gamelog;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * {@link LogTailer} that polls the file. Polling is used instead of a {@code WatchService} because it sees writes
 * to a file another process keeps open on every OS, and it notices the file being replaced without watching the folder.
 *
 * <p>The file is opened only for the moment of each read, with Java's default sharing (read, write and delete), so
 * the game can always write, rename and compress it. A replaced file is recognized by its first bytes changing (they
 * hold the time the game started) or by it becoming shorter than what was read.
 *
 * <p>A long session's log can be large: the first read takes only its last {@value #MAX_INITIAL_BYTES} bytes.
 */
public final class PollingLogTailer implements LogTailer {

    private static final Logger log = LoggerFactory.getLogger(PollingLogTailer.class);
    static final int MAX_INITIAL_BYTES = 4 * 1024 * 1024;
    private static final int HEAD_BYTES = 128;
    private static final int CHUNK_BYTES = 64 * 1024;

    private final Path file;
    private final Listener listener;
    private final Duration interval;
    private final GameLogParser parser = new GameLogParser();
    private final ByteArrayOutputStream partial = new ByteArrayOutputStream();
    private final Thread thread;
    private volatile boolean closed;

    /** Where the next read starts; -1 before the file was read. */
    private long position = -1;
    /** The first bytes of the file as last read, to recognize a replaced file. */
    private byte[] head = new byte[0];
    private boolean skipFirstLine;
    private Boolean exists;
    private Instant lastModified;

    private PollingLogTailer(Path file, Listener listener, Duration interval, boolean background) {
        this.file = file;
        this.listener = listener;
        this.interval = interval;
        this.thread = background ? Thread.ofPlatform().name("log-tailer").daemon(true).start(this::run) : null;
    }

    /** A tailer without a thread: the caller calls {@link #poll}. For tests. */
    static PollingLogTailer manual(Path logFile, Listener listener) {
        return new PollingLogTailer(logFile, listener, Duration.ZERO, false);
    }

    /** A {@link LogTailer.Factory} that checks the file four times a second. */
    public static LogTailer start(Path logFile, Listener listener) {
        return start(logFile, listener, Duration.ofMillis(250));
    }

    public static LogTailer start(Path logFile, Listener listener, Duration interval) {
        return new PollingLogTailer(logFile.toAbsolutePath().normalize(), listener, interval, true);
    }

    @Override
    public void close() {
        closed = true;
        if (thread != null) {
            thread.interrupt();
        }
    }

    private void run() {
        while (!closed) {
            try {
                poll();
            } catch (RuntimeException e) {
                log.warn("Following {} failed", file, e);
            }
            try {
                Thread.sleep(interval);
            } catch (InterruptedException e) {
                return;
            }
        }
    }

    /** One check of the file. Package-private so tests can drive it without timing. */
    void poll() {
        BasicFileAttributes attributes;
        try {
            attributes = Files.readAttributes(file, BasicFileAttributes.class);
        } catch (IOException e) {
            gone();
            return;
        }
        Instant modified = attributes.lastModifiedTime().toInstant();
        if (!Boolean.TRUE.equals(exists) || !modified.equals(lastModified)) {
            exists = true;
            lastModified = modified;
            listener.onFileState(true, modified);
        }
        try (FileChannel channel = FileChannel.open(file, StandardOpenOption.READ)) {
            read(channel);
        } catch (NoSuchFileException e) {
            gone();
        } catch (IOException e) {
            log.debug("Cannot read {}: {}", file, e.toString());
        }
    }

    private void gone() {
        flushPending();
        if (!Boolean.FALSE.equals(exists)) {
            exists = false;
            lastModified = null;
            listener.onFileState(false, null);
        }
        // Whatever appears next is a new session.
        if (position >= 0) {
            position = -2;
        }
    }

    private void read(FileChannel channel) throws IOException {
        long size = channel.size();
        byte[] currentHead = readHead(channel, size);
        boolean replaced = position == -2 || (position >= 0 && (size < position || !startsWith(currentHead, head)));
        if (replaced) {
            flushPending();
            partial.reset();
            parser.reset();
            listener.onNewSession();
            position = 0;
        } else if (position < 0) {
            position = Math.max(0, size - MAX_INITIAL_BYTES);
            // Starting in the middle of a long log: the first line read is cut, drop it.
            skipFirstLine = position > 0;
        }
        head = currentHead;
        if (size <= position) {
            flushPending();
            return;
        }
        List<String> lines = new ArrayList<>();
        ByteBuffer buffer = ByteBuffer.allocate(CHUNK_BYTES);
        channel.position(position);
        while (position < size) {
            buffer.clear();
            buffer.limit((int) Math.min(CHUNK_BYTES, size - position));
            int read = channel.read(buffer);
            if (read <= 0) {
                break;
            }
            position += read;
            byte[] bytes = buffer.array();
            for (int i = 0; i < read; i++) {
                byte b = bytes[i];
                if (b == '\n') {
                    if (skipFirstLine) {
                        skipFirstLine = false;
                        partial.reset();
                        continue;
                    }
                    lines.add(decode());
                } else {
                    partial.write(b);
                }
            }
        }
        List<LogEntry> entries = parser.feed(lines);
        if (!entries.isEmpty()) {
            listener.onEntries(entries);
        }
    }

    private String decode() {
        String line = partial.toString(StandardCharsets.UTF_8);
        partial.reset();
        return line.endsWith("\r") ? line.substring(0, line.length() - 1) : line;
    }

    /** Sends the entry held back for following lines: nothing new arrived, so it is complete. */
    private void flushPending() {
        parser.flush().ifPresent(entry -> listener.onEntries(List.of(entry)));
    }

    private static byte[] readHead(FileChannel channel, long size) throws IOException {
        ByteBuffer buffer = ByteBuffer.allocate((int) Math.min(HEAD_BYTES, size));
        int read = 0;
        while (buffer.hasRemaining() && read >= 0) {
            read = channel.read(buffer, buffer.position());
        }
        return Arrays.copyOf(buffer.array(), buffer.position());
    }

    /** Whether the file still starts with the bytes seen before; a head that was still growing may have grown. */
    private static boolean startsWith(byte[] current, byte[] previous) {
        return current.length >= previous.length && Arrays.equals(current, 0, previous.length, previous, 0, previous.length);
    }
}
