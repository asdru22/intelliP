package com.asdrucorp.intellip.project;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class ProjectNamesTest {

    @Test
    void derivesNamespaceFromProjectName() {
        assertThat(ProjectNames.deriveNamespace("Graph Thing!")).isEqualTo("graph_thing");
        assertThat(ProjectNames.deriveNamespace("  my-pack.v2 ")).isEqualTo("my-pack.v2");
        assertThat(ProjectNames.deriveNamespace("Über Pack")).isEqualTo("ber_pack");
    }

    @Test
    void validatesNamespaces() {
        assertThat(ProjectNames.isValidNamespace("graph_thing")).isTrue();
        assertThat(ProjectNames.isValidNamespace("Graph")).isFalse();
        assertThat(ProjectNames.isValidNamespace("a b")).isFalse();
        assertThat(ProjectNames.isValidNamespace("")).isFalse();
    }

    @Test
    void rejectsFolderNamesWindowsCannotCreate() {
        assertThat(ProjectNames.folderNameProblem("Graph Thing")).isEmpty();
        assertThat(ProjectNames.folderNameProblem("")).isPresent();
        assertThat(ProjectNames.folderNameProblem("a/b")).isPresent();
        assertThat(ProjectNames.folderNameProblem("what?")).isPresent();
        assertThat(ProjectNames.folderNameProblem("trailing.")).isPresent();
        assertThat(ProjectNames.folderNameProblem("CON")).isPresent();
        assertThat(ProjectNames.folderNameProblem("nul.txt")).isPresent();
    }
}
