package com.asdrucorp.intellip.project;

import com.asdrucorp.intellip.git.ReleaseWorkflow;
import com.asdrucorp.intellip.store.Json;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Stream;

/**
 * Writes a new project's files: {@code pack.mcmeta} files, a {@code load}/{@code tick} function pair hooked into
 * the {@code #minecraft:load}/{@code #minecraft:tick} tags, the project's settings ({@code .intellip/project.json}:
 * its version and test world) and a {@code .gitignore} and the release workflow
 * ({@link ReleaseWorkflow}) when git is enabled.
 * Folder names follow the target pack format ({@code function/} since 1.21, {@code functions/} before).
 */
public final class ProjectGenerator {

    private final ProjectSettingsStore settings = new ProjectSettingsStore();

    /** {@code %s} is the message as a JSON string. */
    private static final String LOAD_FUNCTION = """
            # Runs when the world loads and on /reload (see #minecraft:load)
            tellraw @a {"text":%s,"color":"green"}
            """;

    private static final String TICK_FUNCTION = """
            # Runs every tick (see #minecraft:tick)
            """;

    /** {@code %s} is the function id as a JSON string. */
    private static final String FUNCTION_TAG = """
            {
              "values": [%s]
            }
            """;

    private static final String EMPTY_LANG = """
            {}
            """;

    private static final String GITIGNORE = """
            # IDE and OS files
            .idea/
            .vscode/
            .DS_Store
            Thumbs.db

            # Zipped releases
            *.zip
            """;

    /** Creates the files and returns the path of the main function. Fails if the root is a non-empty folder. */
    public Path generate(ProjectSpec spec) throws IOException {
        if (Files.isDirectory(spec.root()) && !isEmpty(spec.root())) {
            throw new IOException("Folder " + spec.root() + " already exists and is not empty");
        }
        Files.createDirectories(spec.root());

        String function = spec.formats().singularDataFolders() ? "function" : "functions";
        Path datapack = spec.datapackDir();
        write(datapack.resolve("pack.mcmeta"), PackMcmeta.dataPack(spec.formats(), spec.description()));
        Path functions = datapack.resolve("data").resolve(spec.namespace()).resolve(function);
        Path load = functions.resolve("load.mcfunction");
        write(load, LOAD_FUNCTION.formatted(Json.COMPACT.toJson(spec.name() + " loaded")));
        write(functions.resolve("tick.mcfunction"), TICK_FUNCTION);
        Path tags = datapack.resolve("data").resolve("minecraft").resolve("tags").resolve(function);
        write(tags.resolve("load.json"), FUNCTION_TAG.formatted(Json.COMPACT.toJson(spec.namespace() + ":load")));
        write(tags.resolve("tick.json"), FUNCTION_TAG.formatted(Json.COMPACT.toJson(spec.namespace() + ":tick")));

        if (spec.resourcePack()) {
            Path resourcepack = spec.resourcepackDir();
            write(resourcepack.resolve("pack.mcmeta"), PackMcmeta.resourcePack(spec.formats(), spec.description()));
            write(resourcepack.resolve("assets").resolve(spec.namespace()).resolve("lang").resolve("en_us.json"),
                    EMPTY_LANG);
        }
        if (spec.git()) {
            write(spec.root().resolve(".gitignore"), GITIGNORE);
            ReleaseWorkflow.write(spec.root());
        }
        settings.save(spec.root(), new ProjectSettings(spec.minecraftVersion(), spec.testWorld()));
        return load;
    }

    private static void write(Path file, String content) throws IOException {
        Files.createDirectories(file.getParent());
        Files.writeString(file, content);
    }

    private static boolean isEmpty(Path dir) throws IOException {
        try (Stream<Path> entries = Files.list(dir)) {
            return entries.findAny().isEmpty();
        }
    }
}
