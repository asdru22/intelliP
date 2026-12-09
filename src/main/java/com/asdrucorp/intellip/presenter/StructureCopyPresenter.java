package com.asdrucorp.intellip.presenter;

import com.asdrucorp.intellip.project.WorldStructures;
import com.asdrucorp.intellip.project.Workspace;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;

/**
 * Drives the Copy Structures from World window (Tools → Copy Structures from World…): lists the structures saved in
 * the project's test world ({@code <world>/generated/<ns>/structures/}), shows where the rules put each one in the
 * project's data packs and copies them ({@link WorldStructures}). Rules are the project's, saved in its
 * {@code .intellip/project.json} as they are edited.
 *
 * <p>All state is touched on the UI thread. Structure files are small and copied right away.
 */
@Component
public class StructureCopyPresenter implements StructureCopyView.Listener {

    private static final Logger log = LoggerFactory.getLogger(StructureCopyPresenter.class);

    /** The rest of the IDE, told what was copied. */
    @FunctionalInterface
    public interface Host {
        /** These files were written into the data packs. */
        void copied(List<Path> files);
    }

    /** The open project: its folder, test world, data packs, structure folder and saved rules. */
    private final Workspace workspace;

    private StructureCopyView view;
    private Host host;
    private List<WorldStructures.Rule> rules = List.of();
    private List<WorldStructures.Copy> copies = List.of();

    public StructureCopyPresenter(Workspace workspace) {
        this.workspace = workspace;
    }

    /** Binds a fresh window, or brings the open one to front, and shows the world's structures. UI thread. */
    public void attach(Supplier<StructureCopyView> views, Host newHost) {
        host = newHost;
        if (view == null) {
            view = views.get();
            view.setListener(this);
        }
        rules = workspace.structureRules();
        view.setRules(rules);
        refresh(null, false);
        view.open();
    }

    /** The world changed (another project opened, Project Settings changed it): read it again if the window is open. */
    public void refreshIfOpen() {
        if (view != null) {
            rules = workspace.structureRules();
            view.setRules(rules);
            refresh(null, false);
        }
    }

    @Override
    public void onRulesChanged(List<WorldStructures.Rule> changed) {
        rules = List.copyOf(changed);
        String problem = null;
        for (int i = 0; i < rules.size() && problem == null; i++) {
            Optional<String> ruleProblem = rules.get(i).problem();
            if (ruleProblem.isPresent()) {
                problem = "Rule " + (i + 1) + ": " + ruleProblem.get();
            }
        }
        if (problem == null) {
            try {
                workspace.saveStructureRules(rules);
            } catch (IOException e) {
                log.warn("Cannot save the structure copy rules", e);
                problem = "Cannot save the rules: " + e.getMessage();
            }
        }
        refresh(problem, problem != null);
    }

    @Override
    public void onCopyRequested(List<String> ids) {
        Set<String> wanted = new HashSet<>(ids);
        copy(copies.stream().filter(copy -> wanted.contains(copy.source().id())).toList());
    }

    @Override
    public void onCopyAllRequested() {
        copy(copies.stream().filter(copy -> copy.status() == WorldStructures.Status.NEW
                || copy.status() == WorldStructures.Status.CHANGED).toList());
    }

    @Override
    public void onRefreshRequested() {
        refresh(null, false);
    }

    @Override
    public void onCloseRequested() {
        if (view != null) {
            view.close();
            view = null;
        }
    }

    private void copy(List<WorldStructures.Copy> chosen) {
        List<Path> written = new ArrayList<>();
        int skipped = 0;
        for (WorldStructures.Copy copy : chosen) {
            if (copy.target() == null) {
                skipped++;
                continue;
            }
            try {
                WorldStructures.copy(copy);
                written.add(copy.target());
            } catch (IOException | RuntimeException e) {
                log.warn("Cannot copy {} to {}", copy.source().file(), copy.target(), e);
                if (!written.isEmpty()) {
                    host.copied(written);
                }
                refresh("Cannot copy " + copy.source().id() + ": " + e.getMessage(), true);
                return;
            }
        }
        if (!written.isEmpty()) {
            host.copied(written);
        }
        String message = written.isEmpty() ? "Nothing to copy: every structure is up to date"
                : "Copied " + written.size() + (written.size() == 1 ? " structure" : " structures");
        if (skipped > 0) {
            message += " (" + skipped + " without a rule skipped)";
        }
        refresh(message, false);
    }

    private void refresh(String message, boolean error) {
        Optional<WorldStructures.Setup> setup = setup();
        copies = setup.map(WorldStructures.Setup::plan).orElse(List.of());
        view.setSource(source());
        view.setPacks(packNames());
        view.setRows(copies.stream().map(this::row).toList());
        if (message == null) {
            message = defaultMessage(setup);
            error = setup.isEmpty() || setupProblem() != null;
        }
        view.setMessage(message, error);
    }

    private String defaultMessage(Optional<WorldStructures.Setup> setup) {
        String problem = setupProblem();
        if (problem != null) {
            return problem;
        }
        if (copies.isEmpty()) {
            return "The world has no saved structures yet: save one with a structure block";
        }
        long waiting = copies.stream().filter(copy -> copy.status() == WorldStructures.Status.NEW
                || copy.status() == WorldStructures.Status.CHANGED).count();
        long untaken = copies.stream().filter(copy -> copy.status() == WorldStructures.Status.NO_RULE).count();
        String text = waiting == 0 ? "Every structure is up to date" : waiting + " new or changed";
        return untaken == 0 ? text : text + ", " + untaken + " without a rule";
    }

    /** Why nothing can be listed, or null. */
    private String setupProblem() {
        if (workspace.root().isEmpty()) {
            return "Open a project first";
        }
        if (workspace.testWorld().isEmpty()) {
            return "The project has no test world: link one in File → Project Settings…";
        }
        if (workspace.dataPacks().isEmpty() && rules.stream().allMatch(rule -> rule.pack().isEmpty())) {
            return "The project has no data pack to copy structures into";
        }
        return null;
    }

    private Optional<WorldStructures.Setup> setup() {
        return workspace.worldStructures(rules);
    }

    private String source() {
        Optional<Path> world = workspace.testWorld();
        return world.map(dir -> "World " + dir.getFileName() + "  ·  " + dir.resolve(WorldStructures.GENERATED))
                .orElse("No test world");
    }

    private List<String> packNames() {
        Optional<Path> root = workspace.root();
        return workspace.dataPacks().stream()
                .map(pack -> root.isPresent() && pack.startsWith(root.get()) ? root.get().relativize(pack).toString()
                        : pack.toString())
                .map(name -> name.replace('\\', '/'))
                .toList();
    }

    private StructureCopyView.Row row(WorldStructures.Copy copy) {
        return new StructureCopyView.Row(copy.source().id(), copy.target() == null ? "" : shown(copy.target()),
                copy.status(), copy.target() != null);
    }

    private String shown(Path file) {
        Optional<Path> root = workspace.root();
        String text = root.isPresent() && file.startsWith(root.get()) ? root.get().relativize(file).toString()
                : file.toString();
        return text.replace('\\', '/');
    }
}
