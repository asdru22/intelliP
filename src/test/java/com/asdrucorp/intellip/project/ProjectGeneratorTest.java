package com.asdrucorp.intellip.project;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ProjectGeneratorTest {

    static final PackFormats MODERN = new PackFormats(new PackVersion(121, 0), new PackVersion(97, 1));
    static final PackFormats PLURAL = new PackFormats(PackVersion.of(26), PackVersion.of(22));

    @TempDir
    Path temp;

    @Test
    void createsDataPackResourcePackAndGitignore() throws IOException {
        Path root = temp.resolve("Graph Thing");
        Path main = new ProjectGenerator().generate(spec(root, MODERN, true, true));

        assertThat(main).isEqualTo(root.resolve("datapack/data/graph/function/load.mcfunction"));
        assertThat(new ProjectSettingsStore().load(root).minecraftVersion()).isEqualTo(spec(root, MODERN, true, true).minecraftVersion());
        assertThat(Files.readString(main)).isEqualTo("""
                # Runs when the world loads and on /reload (see #minecraft:load)
                tellraw @a {"text":"Graph Thing loaded","color":"green"}
                """);
        assertThat(root.resolve("datapack/data/graph/function/tick.mcfunction")).isRegularFile();
        assertThat(Files.readString(root.resolve("datapack/data/minecraft/tags/function/load.json"))).isEqualTo("""
                {
                  "values": ["graph:load"]
                }
                """);
        assertThat(Files.readString(root.resolve("datapack/data/minecraft/tags/function/tick.json")))
                .contains("graph:tick");
        assertThat(Files.readString(root.resolve("datapack/pack.mcmeta"))).isEqualTo("""
                {
                  "pack": {
                    "min_format": [121, 0],
                    "max_format": [121, 0],
                    "description": ["Graph thing"]
                  }
                }
                """);
        assertThat(Files.readString(root.resolve("resourcepack/pack.mcmeta"))).isEqualTo("""
                {
                  "pack": {
                    "min_format": [97, 1],
                    "max_format": [97, 1],
                    "description": ["Graph thing"]
                  }
                }
                """);
        assertThat(root.resolve("resourcepack/assets/graph/lang/en_us.json")).isRegularFile();
        assertThat(root.resolve(".gitignore")).isRegularFile();
        assertThat(root.resolve(".github/workflows/packs.yml")).isRegularFile();
    }

    @Test
    void olderVersionsGetPluralFoldersAndPackFormat() throws IOException {
        Path root = temp.resolve("old");
        Path main = new ProjectGenerator().generate(spec(root, PLURAL, false, false));

        assertThat(main).isEqualTo(root.resolve("datapack/data/graph/functions/load.mcfunction"));
        assertThat(root.resolve("datapack/data/minecraft/tags/functions/load.json")).isRegularFile();
        assertThat(Files.readString(root.resolve("datapack/pack.mcmeta"))).isEqualTo("""
                {
                  "pack": {
                    "pack_format": 26,
                    "description": ["Graph thing"]
                  }
                }
                """);
        assertThat(root.resolve("resourcepack")).doesNotExist();
        assertThat(root.resolve(".gitignore")).doesNotExist();
    }

    @Test
    void acceptsAnEmptyExistingFolderButNotAFullOne() throws IOException {
        Path empty = Files.createDirectories(temp.resolve("empty"));
        new ProjectGenerator().generate(spec(empty, MODERN, false, false));
        assertThat(empty.resolve("datapack/pack.mcmeta")).isRegularFile();

        assertThatThrownBy(() -> new ProjectGenerator().generate(spec(empty, MODERN, false, false)))
                .isInstanceOf(IOException.class)
                .hasMessageContaining("not empty");
    }

    static ProjectSpec spec(Path root, PackFormats formats, boolean resourcePack, boolean git) {
        return new ProjectSpec(root, root.getFileName().toString(), "graph", "Graph thing", "26.3", formats,
                resourcePack, git, null);
    }
}
