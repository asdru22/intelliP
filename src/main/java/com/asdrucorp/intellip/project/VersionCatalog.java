package com.asdrucorp.intellip.project;

import java.io.IOException;
import java.util.List;

/** Minecraft versions a project can target, and their pack formats. Blocking: call it off the UI thread. */
public interface VersionCatalog {

    record GameVersion(String id, boolean snapshot) {
    }

    /**
     * @param versions      newest first
     * @param latestRelease the default choice, or {@code null} if no release is known
     * @param offline       the version manifest could not be fetched; only cached versions are listed
     */
    record Listing(List<GameVersion> versions, String latestRelease, boolean offline) {

        public Listing {
            versions = List.copyOf(versions);
        }
    }

    Listing versions() throws InterruptedException;

    /** The pack formats the game reports for {@code versionId}. */
    PackFormats packFormats(String versionId) throws IOException, InterruptedException;
}
