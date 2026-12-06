package com.asdrucorp.intellip.project;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The direct and elevated steps are faked, so these tests behave the same with or without symlink rights. */
class PackLinkerTest {

    @TempDir
    Path temp;

    private final List<PackLinker.Link> elevated = new ArrayList<>();
    private final List<Path> direct = new ArrayList<>();

    @Test
    void directSymlinksNeedNoElevation() throws Exception {
        PackLinker linker = new PackLinker(true, elevated::addAll, (link, target) -> direct.add(link));

        assertThat(linker.link(links("a", "b"))).isEqualTo(PackLinker.Method.DIRECT);
        assertThat(direct).containsExactly(temp.resolve("links/a").toAbsolutePath(), temp.resolve("links/b").toAbsolutePath());
        assertThat(elevated).isEmpty();
    }

    @Test
    void refusedSymlinkOnWindowsElevatesTheRemainingLinksOnceNeverAJunction() throws Exception {
        PackLinker linker = new PackLinker(true, elevated::addAll, PackLinkerTest::refuse);

        assertThat(linker.link(links("a", "b"))).isEqualTo(PackLinker.Method.ELEVATED);
        assertThat(elevated).extracting(PackLinker.Link::link)
                .containsExactly(temp.resolve("links/a").toAbsolutePath(), temp.resolve("links/b").toAbsolutePath());
        assertThat(elevated).extracting(PackLinker.Link::target)
                .containsExactly(temp.resolve("a").toAbsolutePath().normalize(), temp.resolve("b").toAbsolutePath().normalize());
    }

    @Test
    void declinedElevationExplainsDeveloperModeAndJunctions() {
        PackLinker linker = new PackLinker(true, links -> {
            throw new IOException("The administrator prompt was declined");
        }, PackLinkerTest::refuse);

        assertThatThrownBy(() -> linker.link(links("a")))
                .isInstanceOf(IOException.class)
                .hasMessageContaining("declined")
                .hasMessageContaining("Developer Mode")
                .hasMessageContaining("junctions");
    }

    @Test
    void otherSystemsReportTheFailureWithoutElevating() {
        PackLinker linker = new PackLinker(false, elevated::addAll, PackLinkerTest::refuse);

        assertThatThrownBy(() -> linker.link(links("a"))).isInstanceOf(FileSystemException.class);
        assertThat(elevated).isEmpty();
    }

    @Test
    void refusesToReplaceAnythingAndCreatesNothing() throws IOException {
        Files.createDirectories(temp.resolve("links/b"));
        PackLinker linker = new PackLinker(true, elevated::addAll, (link, target) -> direct.add(link));

        assertThatThrownBy(() -> linker.link(links("a", "b"))).isInstanceOf(FileAlreadyExistsException.class);
        assertThat(direct).isEmpty();
        assertThat(elevated).isEmpty();
    }

    @Test
    void allowListIsAppendedOnceAndKeepsExistingEntries() throws IOException {
        Path gameDir = Files.createDirectories(temp.resolve("game"));
        Files.writeString(gameDir.resolve("allowed_symlinks.txt"), "D:/elsewhere/datapack");
        PackLinker linker = new PackLinker(true, elevated::addAll);
        Path target = temp.resolve("repo/datapack");

        assertThat(linker.allowSymlinkTarget(gameDir, target)).isTrue();
        assertThat(linker.allowSymlinkTarget(gameDir, target)).isFalse();
        assertThat(Files.readAllLines(gameDir.resolve("allowed_symlinks.txt")))
                .containsExactly("D:/elsewhere/datapack", target.toAbsolutePath().normalize().toString());
    }

    private List<PackLinker.Link> links(String... names) {
        List<PackLinker.Link> links = new ArrayList<>();
        for (String name : names) {
            links.add(new PackLinker.Link(temp.resolve("links").resolve(name), temp.resolve(name)));
        }
        return links;
    }

    private static void refuse(Path link, Path target) throws IOException {
        throw new FileSystemException(link.toString(), null, "A required privilege is not held by the client");
    }
}
