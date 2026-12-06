package com.asdrucorp.intellip.git;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class ReleaseWorkflowTest {

    @TempDir
    Path temp;

    @Test
    void suggestsTheNextVersion() {
        assertThat(ReleaseWorkflow.nextTag(List.of())).isEqualTo("v1.0.0");
        assertThat(ReleaseWorkflow.nextTag(List.of("v1.2.3", "v1.2.2"))).isEqualTo("v1.2.4");
        assertThat(ReleaseWorkflow.nextTag(List.of("v2.9"))).isEqualTo("v2.10");
        assertThat(ReleaseWorkflow.nextTag(List.of("7"))).isEqualTo("8");
        assertThat(ReleaseWorkflow.nextTag(List.of("nightly", "release-1.0.9"))).isEqualTo("release-1.0.10");
    }

    @Test
    void writesTheWorkflowThatZipsPacksAndPublishesTagReleases() throws IOException {
        assertThat(ReleaseWorkflow.exists(temp)).isFalse();
        Path file = ReleaseWorkflow.write(temp);

        assertThat(file).isEqualTo(temp.resolve(".github/workflows/packs.yml"));
        assertThat(ReleaseWorkflow.exists(temp)).isTrue();
        String text = Files.readString(file);
        assertThat(text).contains("tags: ['v*']", "-name pack.mcmeta", "zip -q -r -X", "gh release create",
                "--notes-from-tag", "${GITHUB_REF_NAME//\\//-}", "\\( -name '*.json'");
    }
}
