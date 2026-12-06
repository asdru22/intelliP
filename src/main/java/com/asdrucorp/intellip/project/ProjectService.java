package com.asdrucorp.intellip.project;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Creates a project: files first (with its {@link ProjectSettings}: version and test world), then the optional git
 * repository and links into the test world.
 */
public final class ProjectService implements ProjectCreator {

    private final ProjectGenerator generator;
    private final GitInitializer git;
    private final WorldLinker links;

    public ProjectService(ProjectGenerator generator, GitInitializer git, PackLinker linker) {
        this.generator = generator;
        this.git = git;
        this.links = new WorldLinker(linker);
    }

    @Override
    public CreatedProject create(ProjectSpec spec) throws IOException, InterruptedException {
        Path mainFunction = generator.generate(spec);
        List<String> notes = new ArrayList<>();
        List<String> warnings = new ArrayList<>();

        if (spec.git()) {
            try {
                git.init(spec.root());
                notes.add("initialized a Git repository");
            } catch (IOException e) {
                warnings.add("Git: " + e.getMessage());
            }
        }
        Optional<Path> world = spec.world();
        boolean linked = world.isPresent() && link(spec, world.get(), notes, warnings);
        return new CreatedProject(spec.name(), spec.root(), mainFunction, notes, warnings, linked);
    }

    /** Links the packs into {@code world}; true when new links were created. */
    private boolean link(ProjectSpec spec, Path world, List<String> notes, List<String> warnings)
            throws InterruptedException {
        List<PackFolder> packs = new ArrayList<>();
        packs.add(new PackFolder(spec.datapackDir(), PackFolder.Kind.DATA));
        if (spec.resourcePack()) {
            packs.add(new PackFolder(spec.resourcepackDir(), PackFolder.Kind.RESOURCE));
        }
        WorldLinker.Outcome outcome = links.link(WorldLinker.plan(spec.name(), packs, world), world);
        notes.addAll(outcome.notes());
        warnings.addAll(outcome.warnings());
        return outcome.linked();
    }
}
