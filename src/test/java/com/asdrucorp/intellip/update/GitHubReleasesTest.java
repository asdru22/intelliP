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
                {"name": "intelliP-0.2.57.exe", "size": 1234, "browser_download_url": "https://x/intelliP-0.2.57.exe"},
                {"name": "intelliP-0.2.57.exe.sha256", "size": 90, "browser_download_url": "https://x/intelliP-0.2.57.exe.sha256"}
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
        assertThat(release.checksum()).isEqualTo(URI.create("https://x/intelliP-0.2.57.exe.sha256"));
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
    void releaseWithoutChecksumHasNone() {
        String json = RELEASE.replace("intelliP-0.2.57.exe.sha256", "notes.txt");
        assertThat(GitHubReleases.parse(json).orElseThrow().checksum()).isNull();
    }

    @Test
    void readsSha256sumFiles() throws IOException {
        String hash = "a".repeat(64);
        assertThat(GitHubReleases.expectedSha256(hash.toUpperCase() + "  intelliP-0.2.57.exe\n")).isEqualTo(hash);
        assertThatThrownBy(() -> GitHubReleases.expectedSha256("nothing here")).isInstanceOf(IOException.class);
    }

    @Test
    void hashesFiles(@TempDir Path dir) throws IOException {
        Path file = Files.writeString(dir.resolve("abc.txt"), "abc");
        assertThat(GitHubReleases.sha256(file))
                .isEqualTo("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad");
    }

    @Test
    void downloadWithoutChecksumIsRefused(@TempDir Path dir) {
        Release release = GitHubReleases.parse(RELEASE.replace("intelliP-0.2.57.exe.sha256", "notes.txt")).orElseThrow();
        assertThatThrownBy(() -> new GitHubReleases("o/r").download(release, dir, (bytes, total) -> {
        })).isInstanceOf(IOException.class).hasMessageContaining("checksum");
    }
}
