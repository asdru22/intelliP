package com.asdrucorp.intellip.project;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

/** Creates real links in a temporary folder, without UAC prompts (see {@link TestLinkers}). */
class ProjectServiceTest {

    @TempDir
    Path temp;

    private final ProjectService service = new ProjectService(new ProjectGenerator(),
            new GitInitializer("intellip-no-such-git"), TestLinkers.withoutUac());

    @Test
    void linksBothPacksAndAllowsBothTargets() throws Exception {
        Path gameDir = temp.resolve(".minecraft");
        Path world = Files.createDirectories(gameDir.resolve("saves/Test"));
        Files.createFile(world.resolve("level.dat"));
        Path root = temp.resolve("repo/Graph Thing");

        CreatedProject created = service.create(new ProjectSpec(root, "Graph Thing", "graph", "Graph thing", "26.3",
                ProjectGeneratorTest.MODERN, true, false, world));

        assertThat(created.warnings()).isEmpty();
        assertThat(created.linked()).isTrue();
        assertThat(created.notes()).hasSize(2);
        assertThat(world.resolve("datapacks/Graph Thing/pack.mcmeta")).isRegularFile();
        assertThat(gameDir.resolve("resourcepacks/Graph Thing/pack.mcmeta")).isRegularFile();
        assertThat(Files.readAllLines(gameDir.resolve("allowed_symlinks.txt"))).containsExactly(
                root.resolve("datapack").toAbsolutePath().normalize().toString(),
                root.resolve("resourcepack").toAbsolutePath().normalize().toString());

        // Edits in the project are what the game sees.
        Files.writeString(root.resolve("datapack/data/graph/function/tick.mcfunction"), """
                say hi
                """);
        assertThat(world.resolve("datapacks/Graph Thing/data/graph/function/tick.mcfunction")).hasContent("say hi");
    }

    @Test
    void missingGitIsAWarningNotAFailure() throws Exception {
        Path root = temp.resolve("with-git");
        CreatedProject created = service.create(new ProjectSpec(root, "with-git", "graph", "x", "26.3",
                ProjectGeneratorTest.MODERN, false, true, null));

        assertThat(created.mainFunction()).isRegularFile();
        assertThat(created.warnings()).singleElement().asString().startsWith("Git:");
        assertThat(created.linked()).isFalse();
    }

    @Test
    void anExistingLinkPathIsAWarningAndNothingIsLinked() throws Exception {
        Path gameDir = temp.resolve("game");
        Path world = Files.createDirectories(gameDir.resolve("saves/W"));
        Files.createFile(world.resolve("level.dat"));
        Files.createDirectories(world.resolve("datapacks/p"));

        CreatedProject created = service.create(new ProjectSpec(temp.resolve("p"), "p", "p", "x", "26.3",
                ProjectGeneratorTest.MODERN, true, false, world));

        assertThat(created.mainFunction()).isRegularFile();
        assertThat(created.warnings()).singleElement().asString().startsWith("Links:").contains("already exists");
        assertThat(created.linked()).isFalse();
        assertThat(gameDir.resolve("resourcepacks/p")).doesNotExist();
        assertThat(gameDir.resolve("allowed_symlinks.txt")).doesNotExist();
    }
}
