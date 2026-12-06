package com.asdrucorp.intellip.update;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Optional;

/** Where releases are published (GitHub Releases); a port so presenters are tested without network. */
public interface UpdateSource {

    /** The latest release that has an installer; empty when there is none. */
    Optional<Release> latest() throws IOException, InterruptedException;

    /**
     * Downloads the release's installer into {@code directory} and checks it against the release's published SHA-256.
     * A release without a checksum is refused: an installer is never run unchecked.
     *
     * @return the verified installer
     */
    Path download(Release release, Path directory, Progress progress) throws IOException, InterruptedException;

    @FunctionalInterface
    interface Progress {
        /** @param total the size in bytes, 0 when unknown */
        void downloaded(long bytes, long total);
    }
}
