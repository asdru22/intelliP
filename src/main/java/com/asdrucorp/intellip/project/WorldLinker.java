package com.asdrucorp.intellip.project;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Links a project's packs into a test world: data packs into {@code <world>/datapacks/}, resource packs into the
 * {@code resourcepacks/} folder of the game directory that owns the world, and allows each target in
 * {@code allowed_symlinks.txt}. Also tells which links exist and removes them again (only links to the pack itself;
 * a real folder in the way is never touched). Blocking: call it off the UI thread.
 */
public final class WorldLinker {

    /** Where one pack's link goes. */
    public enum State {
        /** A link to the pack is there. */
        LINKED,
        /** Nothing is there yet. */
        MISSING,
        /** Something else is there: another pack's link, or a real folder. */
        TAKEN,
        /** The world is not inside a {@code saves} folder, so its game's {@code resourcepacks} folder is unknown. */
        NO_FOLDER
    }

    /**
     * One pack's link.
     *
     * @param link where the link goes, or {@code null} with {@link State#NO_FOLDER}
     */
    public record PlannedLink(PackFolder pack, Path link, State state) {
    }

    /**
     * What linking did, as short lowercase phrases ("linked the data pack into world 'Test' (symbolic link)").
     *
     * @param linked whether new links were created (Minecraft reads {@code allowed_symlinks.txt} only on start)
     */
    public record Outcome(List<String> notes, List<String> warnings, boolean linked) {

        public Outcome {
            notes = List.copyOf(notes);
            warnings = List.copyOf(warnings);
        }

        public Outcome(List<String> notes, List<String> warnings) {
            this(notes, warnings, false);
        }
    }

    private final PackLinker linker;

    public WorldLinker(PackLinker linker) {
        this.linker = linker;
    }

    /**
     * Where each pack's link goes. Links are named after the project; when the project has more than one pack of a
     * kind, the pack's folder name is added ({@code Project-datapack}).
     */
    public static List<PlannedLink> plan(String projectName, List<PackFolder> packs, Path world) {
        long dataPacks = packs.stream().filter(pack -> pack.kind() == PackFolder.Kind.DATA).count();
        long resourcePacks = packs.size() - dataPacks;
        List<PlannedLink> planned = new ArrayList<>();
        for (PackFolder pack : packs) {
            boolean data = pack.kind() == PackFolder.Kind.DATA;
            String name = (data ? dataPacks : resourcePacks) > 1 ? projectName + "-" + pack.name() : projectName;
            Optional<Path> folder = data ? Optional.of(MinecraftWorlds.datapacksDirectory(world))
                    : MinecraftWorlds.resourcepacksDirectory(world);
            if (folder.isEmpty()) {
                planned.add(new PlannedLink(pack, null, State.NO_FOLDER));
            } else {
                Path link = folder.get().resolve(name);
                planned.add(new PlannedLink(pack, link, state(link, pack.path())));
            }
        }
        return planned;
    }

    private static State state(Path link, Path target) {
        if (!Files.exists(link, LinkOption.NOFOLLOW_LINKS)) {
            return State.MISSING;
        }
        return pointsAt(link, target) ? State.LINKED : State.TAKEN;
    }

    /** Whether {@code link} is a symbolic link or junction that leads to {@code target}. */
    static boolean pointsAt(Path link, Path target) {
        try {
            boolean reparse = Files.isSymbolicLink(link) || !link.toRealPath().equals(link.toAbsolutePath().normalize());
            return reparse && link.toRealPath().equals(target.toRealPath());
        } catch (IOException e) {
            return false;
        }
    }

    /**
     * Creates the {@link State#MISSING} links of {@code planned} into {@code world}; existing links stay. When any path
     * is {@link State#TAKEN}, nothing is linked, so the world never gets half of the project.
     */
    public Outcome link(List<PlannedLink> planned, Path world) throws InterruptedException {
        List<String> notes = new ArrayList<>();
        List<String> warnings = new ArrayList<>();
        List<PlannedLink> missing = planned.stream().filter(link -> link.state() == State.MISSING).toList();
        for (PlannedLink link : planned) {
            switch (link.state()) {
                case NO_FOLDER -> warnings.add("Resource pack link: " + world
                        + " is not inside a saves folder, so the resourcepacks folder is unknown");
                case TAKEN -> warnings.add("Links: " + link.link() + " already exists");
                default -> {
                }
            }
        }
        if (missing.isEmpty() || planned.stream().anyMatch(link -> link.state() == State.TAKEN)) {
            return new Outcome(notes, warnings);
        }
        PackLinker.Method method;
        try {
            method = linker.link(missing.stream().map(link -> new PackLinker.Link(link.link(), link.pack().path())).toList());
        } catch (IOException e) {
            warnings.add("Links: " + e.getMessage());
            return new Outcome(notes, warnings);
        }
        for (PlannedLink link : missing) {
            notes.add(link.pack().kind() == PackFolder.Kind.DATA
                    ? "linked the data pack into world '" + world.getFileName() + "' (" + method + ")"
                    : "linked the resource pack into " + link.link().getParent());
        }
        Optional<Path> gameDirectory = MinecraftWorlds.gameDirectoryOf(world);
        if (gameDirectory.isPresent()) {
            try {
                for (PlannedLink link : missing) {
                    linker.allowSymlinkTarget(gameDirectory.get(), link.pack().path());
                }
            } catch (IOException e) {
                warnings.add("allowed_symlinks.txt: " + e.getMessage());
            }
        }
        return new Outcome(notes, warnings, true);
    }

    /** Removes the {@link State#LINKED} links of {@code planned}: only the links, never the packs they lead to. */
    public Outcome unlink(List<PlannedLink> planned) {
        List<String> notes = new ArrayList<>();
        List<String> warnings = new ArrayList<>();
        for (PlannedLink link : planned) {
            if (link.state() != State.LINKED || !pointsAt(link.link(), link.pack().path())) {
                continue;
            }
            try {
                Files.delete(link.link());
                notes.add("removed the link " + link.link());
            } catch (IOException e) {
                warnings.add("Cannot remove " + link.link() + ": " + e.getMessage());
            }
        }
        return new Outcome(notes, warnings);
    }
}
