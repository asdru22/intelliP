package com.asdrucorp.intellip.update;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class GitHubReleasesTest {

    private static final String RELEASE = """
            {
              "tag_name": "v0.2.0",
              "name": "Updater",
              "body": "Adds an updater.",
              "html_url": "https://github.com/o/r/releases/tag/v0.2.0",
              "draft": false,
              "prerelease": false,
              "assets": [
                {"name": "intelliP-0.2.0.jar", "size": 10, "browser_download_url": "https://x/intelliP-0.2.0.jar"},
                {"name": "intelliP-0.2.57.exe", "size": 1234, "browser_download_url": "https://x/intelliP-0.2.57.exe",
                 "digest": "sha256:5DDB79A1287F9B34B0BF5122A8B8D00000000000000000000000000000000000"}
              ]
            }
            """;

    @Test
    void readsTheInstallerAndItsChecksum() {
        Release release = GitHubReleases.parse(RELEASE).orElseThrow();

        assertThat(release.version()).isEqualTo(new AppVersion(0, 2, 57));
        assertThat(release.tag()).isEqualTo("v0.2.0");
        assertThat(release.name()).isEqualTo("Updater");
        assertThat(release.notes()).isEqualTo("Adds an updater.");
        assertThat(release.installerName()).isEqualTo("intelliP-0.2.57.exe");
        assertThat(release.installer()).isEqualTo(URI.create("https://x/intelliP-0.2.57.exe"));
        assertThat(release.size()).isEqualTo(1234);
        assertThat(release.sha256()).isEqualTo("5ddb79a1287f9b34b0bf5122a8b8d00000000000000000000000000000000000");
    }

    @Test
    void releaseWithoutInstallerIsNoUpdate() {
        String json = RELEASE.replace("intelliP-0.2.57.exe\"", "intelliP-0.2.57.msi\"");
        assertThat(GitHubReleases.parse(json)).isEmpty();
    }

    @Test
    void preReleasesAreNeverOffered() {
        assertThat(GitHubReleases.parse(RELEASE.replace("\"prerelease\": false", "\"prerelease\": true"))).isEmpty();
    }

    @Test
    void installerWithoutDigestHasNoChecksum() {
        String json = RELEASE.replace("\"digest\"", "\"other\"");
        assertThat(GitHubReleases.parse(json).orElseThrow().sha256()).isNull();
    }

    @Test
    void readsOnlySha256Digests() {
        String hash = "a".repeat(64);
        assertThat(GitHubReleases.sha256Digest("sha256:" + hash.toUpperCase())).isEqualTo(hash);
        assertThat(GitHubReleases.sha256Digest("sha512:" + hash)).isNull();
        assertThat(GitHubReleases.sha256Digest("")).isNull();
        assertThat(GitHubReleases.sha256Digest(null)).isNull();
    }

    @Test
    void hashesFiles(@TempDir Path dir) throws IOException {
        Path file = Files.writeString(dir.resolve("abc.txt"), "abc");
        assertThat(GitHubReleases.sha256(file))
                .isEqualTo("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad");
    }

    @Test
    void downloadWithoutChecksumIsRefused(@TempDir Path dir) {
        Release release = GitHubReleases.parse(RELEASE.replace("sha256:", "md5:")).orElseThrow();
        assertThatThrownBy(() -> new GitHubReleases("o/r").download(release, dir, (bytes, total) -> {
        })).isInstanceOf(IOException.class).hasMessageContaining("checksum");
    }
}
