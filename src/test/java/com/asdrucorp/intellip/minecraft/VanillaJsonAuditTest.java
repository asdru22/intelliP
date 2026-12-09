package com.asdrucorp.intellip.minecraft;

import com.asdrucorp.intellip.language.GameKnowledge;

import com.asdrucorp.intellip.language.BlockStates;
import com.asdrucorp.intellip.language.DataPackContents;
import com.asdrucorp.intellip.language.DataResources;
import com.asdrucorp.intellip.language.Diagnostic;
import com.asdrucorp.intellip.language.Languages;
import com.asdrucorp.intellip.language.RegistryData;
import com.asdrucorp.intellip.language.bytecode.ClassIndex;
import com.asdrucorp.intellip.language.bytecode.GameComponents;
import com.asdrucorp.intellip.language.json.JsonSchema;
import com.asdrucorp.intellip.language.json.Shape;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Learns the JSON schema from the real game ({@code ~/.intellip/minecraft/<version>/}) and diagnoses every vanilla data
 * file and every client jar asset with it: what the game ships is valid, so none may warn. This is the check that keeps
 * the codec readers honest (ranges, enum names, references, removed keys). Skipped where no version with its server jar
 * and reports is cached (CI, a fresh checkout); tests stay offline.
 */
class VanillaJsonAuditTest {

    @Test
    void everyVanillaFileGivesNoWarning() throws IOException {
        for (Path version : cachedVersions()) {
            Path reports = version.resolve("generated/reports");
            RegistryData registries = RegistryData.fromReport(json(reports.resolve("registries.json")));
            DataResources resources = VersionLoader.dataResources(version, reports);
            DataPackContents assets = VersionLoader.vanillaAssets(version);
            ClassIndex classes = VersionLoader.gameClasses(version);
            JsonSchema schema = VersionLoader.learnJsonSchema(version, registries, resources, classes, assets,
                    GameComponents.read(classes));
            BlockStates blocks = BlockStates.fromReport(json(reports.resolve("blocks.json")));
            Languages support = VersionLoader.languages(json(reports.resolve("commands.json")),
                    GameKnowledge.EMPTY.withRegistries(registries).withResources(resources).withSchema(schema)
                            .withVanillaAssets(assets).withBlocks(blocks), "audit");

            int[] ranged = {0, 0};
            walk(schema, shape -> {
                ranged[0] += shape.range() != null && shape.range().bounded() ? 1 : 0;
                ranged[1] += shape.allowed().isEmpty() ? 0 : 1;
            });
            assertThat(ranged[0]).as("positions with a number range").isPositive();
            assertThat(ranged[1]).as("positions with enum names").isPositive();

            List<String> problems = new ArrayList<>();
            int[] files = {0};
            VanillaDataPack.readJsonFiles(version, (path, content) -> {
                files[0]++;
                diagnose(support, "/audit/data/" + path, new String(content.readAllBytes(), StandardCharsets.UTF_8),
                        problems);
            });
            VanillaDataPack.readAssetJsonFiles(version, (path, content) -> {
                files[0]++;
                diagnose(support, "/audit/assets/" + path, new String(content.readAllBytes(), StandardCharsets.UTF_8),
                        problems);
            });
            assertThat(files[0]).isGreaterThan(1000);
            assertThat(problems).as(version.getFileName() + ": warnings in vanilla files")
                    .isEmpty();
        }
    }

    private static void diagnose(Languages support, String path, String text, List<String> problems) {
        for (Diagnostic diagnostic : support.forFile(path).diagnose(text)) {
            if (problems.size() < 40) {
                String excerpt = text.substring(diagnostic.start(), Math.min(diagnostic.end(), diagnostic.start() + 60));
                problems.add(path + ": " + diagnostic.message() + " [" + excerpt + "]");
            }
        }
    }

    private static void walk(JsonSchema schema, Consumer<Shape> visitor) {
        Set<Shape> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        Deque<Shape> pending = new ArrayDeque<>(schema.roots().values());
        schema.tables().values().forEach(types -> pending.addAll(types.values()));
        while (!pending.isEmpty()) {
            Shape shape = pending.pop();
            if (!seen.add(shape)) {
                continue;
            }
            visitor.accept(shape);
            pending.addAll(shape.fields().values());
            pending.addAll(shape.variants().values());
            if (shape.items() != null) {
                pending.push(shape.items());
            }
            if (shape.any() != null) {
                pending.push(shape.any());
            }
        }
    }

    private static JsonObject json(Path file) throws IOException {
        try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            return JsonParser.parseReader(reader).getAsJsonObject();
        }
    }

    /** Cached versions with a server jar and the reports this needs. */
    private static List<Path> cachedVersions() throws IOException {
        Path cache = Path.of(System.getProperty("user.home"), ".intellip", "minecraft");
        assumeTrue(Files.isDirectory(cache), "no cached versions");
        List<Path> found = new ArrayList<>();
        try (Stream<Path> versions = Files.list(cache)) {
            for (Path version : versions.toList()) {
                Path reports = version.resolve("generated/reports");
                if (Files.isRegularFile(version.resolve("server.jar"))
                        && Files.isRegularFile(reports.resolve("commands.json"))
                        && Files.isRegularFile(reports.resolve("registries.json"))
                        && Files.isRegularFile(reports.resolve("blocks.json"))
                        && Files.isRegularFile(reports.resolve("datapack.json"))) {
                    found.add(version);
                }
            }
        }
        assumeTrue(!found.isEmpty(), "no cached version with its server jar and reports");
        return found;
    }
}
