package com.asdrucorp.intellip.update;

import java.net.URI;

/**
 * A published release that carries a Windows installer.
 *
 * @param version       the installer's version, read from its file name ({@code intelliP-1.2.3.exe})
 * @param tag           the release's git tag
 * @param name          the release's title (the tag when it has none)
 * @param notes         the release notes (Markdown), possibly empty
 * @param page          the release's web page
 * @param installer     where the installer downloads from
 * @param installerName the installer's file name
 * @param size          the installer's size in bytes, 0 when unknown
 * @param checksum      where its SHA-256 ({@code <installer>.sha256}) downloads from; null when the release has none
 */
public record Release(AppVersion version, String tag, String name, String notes, URI page, URI installer,
                      String installerName, long size, URI checksum) {

    public Release {
        notes = notes == null ? "" : notes;
        name = name == null || name.isBlank() ? tag : name;
    }
}
