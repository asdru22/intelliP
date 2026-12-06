package com.asdrucorp.intellip.project;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.regex.PatternSyntaxException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ProjectSearchTest {

    private final ProjectSearch search = new ProjectSearch(List.of(".git"));

    @TempDir
    Path root;

    private Path write(String name, String content) throws IOException {
        Path file = root.resolve(name);
        Files.createDirectories(file.getParent());
        Files.writeString(file, content);
        return file;
    }

    private static ProjectSearch.Query plain(String text) {
        return new ProjectSearch.Query(text, false, false, false);
    }

    @Test
    void findsMatchesWithLineAndColumns() throws IOException {
        Path file = write("a/f.mcfunction", "say hi\r\n  say Hello\n");
        List<ProjectSearch.Match> matches = search.find(root, plain("hello"), _ -> Optional.empty(), 10);
        assertThat(matches).containsExactly(new ProjectSearch.Match(file, 2, 6, 11, "  say Hello"));
    }

    @Test
    void optionsMatchCaseWholeWordAndRegex() throws IOException {
        write("f.txt", "cat Cat concat\n");
        assertThat(search.find(root, new ProjectSearch.Query("cat", true, false, false), _ -> Optional.empty(), 10)).hasSize(2);
        assertThat(search.find(root, new ProjectSearch.Query("cat", false, true, false), _ -> Optional.empty(), 10)).hasSize(2);
        assertThat(search.find(root, new ProjectSearch.Query("c.t", false, false, true), _ -> Optional.empty(), 10)).hasSize(3);
        assertThatThrownBy(() -> search.find(root, new ProjectSearch.Query("(", false, false, true), _ -> Optional.empty(), 10))
                .isInstanceOf(PatternSyntaxException.class);
    }

    @Test
    void skipsExcludedFoldersBinaryFilesAndStopsAtTheLimit() throws IOException {
        write(".git/config", "needle");
        Files.write(root.resolve("bin.dat"), new byte[]{'n', 'e', 'e', 'd', 'l', 'e', 0, 1});
        write("a.txt", "needle needle needle");
        assertThat(search.find(root, plain("needle"), _ -> Optional.empty(), 100)).hasSize(3);
        assertThat(search.find(root, plain("needle"), _ -> Optional.empty(), 2)).hasSize(2);
    }

    @Test
    void openTextWinsOverTheFileOnDisk() throws IOException {
        Path file = write("a.txt", "old");
        List<ProjectSearch.Match> matches = search.find(root, plain("new"), _ -> Optional.of("new text"), 10);
        assertThat(matches).extracting(ProjectSearch.Match::file).containsExactly(file);
    }

    @Test
    void replacesLiterallyOrWithGroups() {
        assertThat(ProjectSearch.replaceAll("a.b a.b", plain("a.b"), "$1")).isEqualTo("$1 $1");
        assertThat(ProjectSearch.replaceAll("x1 x2", new ProjectSearch.Query("x(\\d)", false, false, true), "y$1")).isEqualTo("y1 y2");
        assertThat(ProjectSearch.count("aaa", plain("a"))).isEqualTo(3);
    }

    @Test
    void findsFilesByNameBestFirst() throws IOException {
        Path exact = write("data/x/function/tick.mcfunction", "");
        Path contains = write("data/x/function/ticking.mcfunction", "");
        Path fuzzy = write("data/x/function/test_icky.mcfunction", "");
        write("data/x/function/other.mcfunction", "");
        write(".git/tick", "");
        assertThat(search.findFiles(root, "tick", 10)).containsExactly(exact, contains, fuzzy);
        assertThat(search.findFiles(root, "tck", 10)).containsExactlyInAnyOrder(exact, contains, fuzzy);
        assertThat(search.findFiles(root, "*.mcfunction", 10)).hasSize(4);
        assertThat(search.findFiles(root, "x/function/oth", 10)).hasSize(1);
        assertThat(search.findFiles(root, "  ", 10)).isEmpty();
    }
}
