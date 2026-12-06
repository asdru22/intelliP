package com.asdrucorp.intellip.minecraft;

import com.asdrucorp.intellip.app.ImageIoPngCodec;
import com.asdrucorp.intellip.pixelart.Pixels;
import com.asdrucorp.intellip.structure.AssetSource;
import com.asdrucorp.intellip.structure.BlockLibrary;
import com.asdrucorp.intellip.structure.Camera;
import com.asdrucorp.intellip.structure.NbtIo;
import com.asdrucorp.intellip.structure.Rasterizer;
import com.asdrucorp.intellip.structure.StructureScene;
import com.asdrucorp.intellip.structure.StructureTemplate;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Reads every structure file of the real game ({@code ~/.intellip/minecraft/<version>/}, the game jar the data generator
 * extracted): each must read, write back to the same tree, give in-range palette indices, and draw every block from a
 * model of the client jar. Skipped where no version
 * with an extracted game jar is cached; tests stay offline.
 */
class VanillaStructureAuditTest {

    @Test
    void everyVanillaStructureReads() throws IOException {
        List<Path> jars = extractedJars();
        assumeTrue(!jars.isEmpty(), "no extracted game jar cached");
        for (Path jarPath : jars) {
            List<String> problems = new ArrayList<>();
            int files = 0;
            try (ZipFile jar = new ZipFile(jarPath.toFile())) {
                Enumeration<? extends ZipEntry> entries = jar.entries();
                while (entries.hasMoreElements()) {
                    ZipEntry entry = entries.nextElement();
                    if (!entry.getName().startsWith("data/") || !entry.getName().endsWith(".nbt")) {
                        continue;
                    }
                    files++;
                    try (InputStream in = jar.getInputStream(entry)) {
                        NbtIo.NbtFile file = NbtIo.read(in.readAllBytes());
                        if (!NbtIo.read(NbtIo.write(file)).equals(file)) {
                            problems.add(entry.getName() + ": differs after writing back");
                        }
                        StructureTemplate structure = StructureTemplate.of(file.root());
                        for (StructureTemplate.Block block : structure.blocks()) {
                            for (int p = 0; p < structure.palettes().size(); p++) {
                                if (structure.stateOf(block, p) == null) {
                                    problems.add(entry.getName() + ": state " + block.state() + " outside palette " + p);
                                }
                            }
                        }
                    } catch (IOException e) {
                        problems.add(entry.getName() + ": " + e.getMessage());
                    }
                }
            }
            assertThat(files).as("structure files in " + jarPath).isPositive();
            assertThat(problems).as(jarPath.toString()).isEmpty();
        }
    }

    /**
     * Every block state vanilla structures use resolves to a model of the client jar (none drawn as missing), and a few
     * structures render to {@code target/structure-previews/} for a look.
     */
    @Test
    void everyBlockOfVanillaStructuresHasAModel() throws IOException {
        List<Path> jars = extractedJars();
        assumeTrue(!jars.isEmpty(), "no extracted game jar cached");
        for (Path jarPath : jars) {
            Path versionDir = jarPath;
            while (!versionDir.getParent().getFileName().toString().equals("minecraft")) {
                versionDir = versionDir.getParent();
            }
            Path client = versionDir.resolve("client.jar");
            if (!Files.isRegularFile(client)) {
                continue;
            }
            Map<String, StructureTemplate> structures = new TreeMap<>();
            try (ZipFile jar = new ZipFile(jarPath.toFile())) {
                Enumeration<? extends ZipEntry> entries = jar.entries();
                while (entries.hasMoreElements()) {
                    ZipEntry entry = entries.nextElement();
                    if (entry.getName().startsWith("data/") && entry.getName().endsWith(".nbt")) {
                        try (InputStream in = jar.getInputStream(entry)) {
                            structures.put(entry.getName(), StructureTemplate.of(NbtIo.read(in.readAllBytes()).root()));
                        }
                    }
                }
            }
            Set<StructureTemplate.BlockState> states = new LinkedHashSet<>();
            structures.values().forEach(structure -> structure.palettes().forEach(states::addAll));
            BlockLibrary library;
            try (AssetSource assets = AssetSource.jar(client)) {
                library = BlockLibrary.load(states, assets, new ImageIoPngCodec());
            }
            List<String> missing = states.stream().filter(state -> library.model(state).missing())
                    .map(Object::toString).toList();
            assertThat(missing).as("block states without a model in " + client).isEmpty();

            Path out = Path.of("target", "structure-previews", versionDir.getFileName().toString());
            Files.createDirectories(out);
            for (String name : List.of("data/minecraft/structure/igloo/top.nbt",
                    "data/minecraft/structure/village/plains/houses/plains_temple_3.nbt",
                    "data/minecraft/structure/shipwreck/rightsideup_full.nbt",
                    "data/minecraft/structure/ruined_portal/portal_1.nbt")) {
                StructureTemplate structure = structures.get(name);
                if (structure == null) {
                    continue;
                }
                StructureScene scene = StructureScene.of(structure, 0, structure.size().y() - 1, library);
                Rasterizer rasterizer = new Rasterizer(640, 480);
                rasterizer.render(scene, Camera.looking(structure.size(), 640, 480), 0xFF1E1F22, 0x90C0C0C0);
                Pixels pixels = new Pixels(640, 480, rasterizer.pixels().clone());
                String file = name.substring(name.lastIndexOf('/') + 1).replace(".nbt", ".png");
                Files.write(out.resolve(file), new ImageIoPngCodec().encode(pixels));
            }
        }
    }

    private static List<Path> extractedJars() throws IOException {
        Path cache = Path.of(System.getProperty("user.home"), ".intellip", "minecraft");
        if (!Files.isDirectory(cache)) {
            return List.of();
        }
        List<Path> found = new ArrayList<>();
        try (Stream<Path> versions = Files.list(cache)) {
            for (Path version : versions.toList()) {
                Path work = version.resolve("work/versions");
                if (Files.isDirectory(work)) {
                    try (Stream<Path> jars = Files.walk(work, 2)) {
                        jars.filter(p -> p.getFileName().toString().startsWith("server-")
                                && p.getFileName().toString().endsWith(".jar")).findFirst().ifPresent(found::add);
                    }
                }
            }
        }
        return found;
    }
}
