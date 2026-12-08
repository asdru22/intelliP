package com.asdrucorp.intellip.presenter;

import com.asdrucorp.intellip.IntelliPProperties;
import com.asdrucorp.intellip.project.CreatedProject;
import com.asdrucorp.intellip.project.MinecraftWorld;
import com.asdrucorp.intellip.project.MinecraftWorlds;
import com.asdrucorp.intellip.project.PackFormats;
import com.asdrucorp.intellip.project.ProjectCreator;
import com.asdrucorp.intellip.project.ProjectNames;
import com.asdrucorp.intellip.project.ProjectSpec;
import com.asdrucorp.intellip.project.VersionCatalog;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.function.Consumer;
import java.util.stream.Stream;

/**
 * Drives the New Project dialog: derives the namespace from the name, loads Minecraft versions and their pack
 * formats in the background, validates the form and creates the project.
 *
 * <p>All state is touched on the UI thread; background results come back through {@link UiExecutor} and are
 * dropped if the dialog they were for has closed.
 */
@Component
public class NewProjectPresenter implements NewProjectView.Listener {

    private final VersionCatalog catalog;
    private final ProjectCreator creator;
    private final MinecraftWorlds worlds;
    private final UiExecutor ui;
    private final Executor background;
    private final Path defaultLocation;

    private final Map<String, PackFormats> formats = new HashMap<>();
    private final Map<String, String> formatErrors = new HashMap<>();
    private final Set<String> pendingFormats = new HashSet<>();

    private NewProjectView view;
    private Consumer<CreatedProject> onCreated = created -> { };
    private NewProjectForm form;
    private String derivedNamespace;
    private VersionCatalog.Listing listing;
    private boolean busy;
    private int session;

    @Autowired
    public NewProjectPresenter(VersionCatalog catalog, ProjectCreator creator, MinecraftWorlds worlds, UiExecutor ui,
                               IntelliPProperties properties, @Qualifier(Workers.BACKGROUND) Executor background) {
        this(catalog, creator, worlds, ui, background,
                properties.projects().resolvedLocation());
    }

    NewProjectPresenter(VersionCatalog catalog, ProjectCreator creator, MinecraftWorlds worlds, UiExecutor ui,
                        Executor background, Path defaultLocation) {
        this.catalog = catalog;
        this.creator = creator;
        this.worlds = worlds;
        this.ui = ui;
        this.background = background;
        this.defaultLocation = defaultLocation;
    }

    /**
     * Binds a fresh dialog and opens it. Must be called on the UI thread. {@code onCreated} runs on the UI thread
     * after the project was written and the dialog closed.
     */
    public void attach(NewProjectView newView, Consumer<CreatedProject> onCreated) {
        this.view = newView;
        this.onCreated = onCreated;
        this.session++;
        this.busy = false;
        this.listing = null;
        this.derivedNamespace = "untitled";
        this.form = new NewProjectForm("untitled", defaultLocation.toString(), derivedNamespace, "", "",
                false, true, true, false, "");
        formatErrors.clear();

        newView.setListener(this);
        newView.setForm(form);
        newView.setVersions(List.of(), null);
        newView.setWorlds(List.of(), null);
        refresh();

        int current = session;
        background.execute(() -> {
            List<MinecraftWorld> found = worlds.list();
            ui.execute(() -> onWorldsFound(current, found));
        });
        background.execute(() -> {
            try {
                VersionCatalog.Listing loaded = catalog.versions();
                ui.execute(() -> onVersionsLoaded(current, loaded));
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        });
        newView.open();
    }

    @Override
    public void onFormChanged(NewProjectForm changed) {
        if (busy || view == null) {
            return;
        }
        NewProjectForm previous = form;
        NewProjectForm next = changed;
        if (!next.name().equals(previous.name()) && next.namespace().equals(derivedNamespace)) {
            derivedNamespace = ProjectNames.deriveNamespace(next.name());
            next = next.withNamespace(derivedNamespace);
            view.setNamespace(derivedNamespace);
        }
        form = next;
        if (next.includeSnapshots() != previous.includeSnapshots() && listing != null) {
            pushVersions();
        } else if (!next.minecraftVersion().equals(previous.minecraftVersion())) {
            formatErrors.remove(next.minecraftVersion());
            requestFormats(next.minecraftVersion());
        }
        refresh();
    }

    @Override
    public void onCreateRequested() {
        if (busy || view == null || validate().isPresent()) {
            return;
        }
        ProjectSpec spec = new ProjectSpec(projectRoot().orElseThrow(), form.name(), form.namespace(),
                form.description().isBlank() ? form.name() : form.description(),
                form.minecraftVersion(), formats.get(form.minecraftVersion()), form.resourcePack(), form.git(),
                form.linkWorld() ? Path.of(form.worldPath()) : null);
        busy = true;
        view.setCreateEnabled(false);
        view.setBusy(true, "Creating " + spec.root() + "…");
        int current = session;
        NewProjectView target = view;
        background.execute(() -> {
            try {
                CreatedProject created = creator.create(spec);
                ui.execute(() -> {
                    if (current == session) {
                        busy = false;
                        session++;
                        target.close();
                        onCreated.accept(created);
                    }
                });
            } catch (IOException | RuntimeException e) {
                ui.execute(() -> {
                    if (current == session) {
                        busy = false;
                        target.setBusy(false, null);
                        target.showError("Could not create the project: " + e.getMessage());
                        refresh();
                    }
                });
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        });
    }

    @Override
    public void onCancelRequested() {
        if (busy || view == null) {
            return;
        }
        session++;
        view.close();
    }

    private void onWorldsFound(int forSession, List<MinecraftWorld> found) {
        if (forSession != session) {
            return;
        }
        if (form.worldPath().isBlank() && !found.isEmpty()) {
            form = form.withWorldPath(found.getFirst().directory().toString());
        }
        view.setWorlds(found, form.worldPath().isBlank() ? null : form.worldPath());
        refresh();
    }

    private void onVersionsLoaded(int forSession, VersionCatalog.Listing loaded) {
        if (forSession != session) {
            return;
        }
        listing = loaded;
        pushVersions();
        refresh();
    }

    /** Shows the versions allowed by the snapshot filter, keeping the selection when it is still listed. */
    private void pushVersions() {
        List<String> ids = listing.versions().stream()
                .filter(version -> form.includeSnapshots() || !version.snapshot())
                .map(VersionCatalog.GameVersion::id)
                .toList();
        String selected;
        if (ids.contains(form.minecraftVersion())) {
            selected = form.minecraftVersion();
        } else if (listing.latestRelease() != null && ids.contains(listing.latestRelease())) {
            selected = listing.latestRelease();
        } else {
            selected = ids.isEmpty() ? "" : ids.getFirst();
        }
        form = form.withMinecraftVersion(selected);
        view.setVersions(ids, selected.isEmpty() ? null : selected);
        requestFormats(selected);
    }

    private void requestFormats(String version) {
        if (version.isBlank() || formats.containsKey(version) || formatErrors.containsKey(version)
                || !pendingFormats.add(version)) {
            return;
        }
        background.execute(() -> {
            try {
                PackFormats resolved = catalog.packFormats(version);
                ui.execute(() -> {
                    pendingFormats.remove(version);
                    formats.put(version, resolved);
                    refreshIfOpen();
                });
            } catch (IOException | RuntimeException e) {
                ui.execute(() -> {
                    pendingFormats.remove(version);
                    formatErrors.put(version, String.valueOf(e.getMessage()));
                    refreshIfOpen();
                });
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        });
    }

    private void refreshIfOpen() {
        if (view != null && form != null) {
            refresh();
        }
    }

    /** Pushes everything derived from the form: previews, pack format status and validation. */
    private void refresh() {
        view.setProjectPathPreview(projectRoot().map(Path::toString).orElse(""));
        view.setPackFormatInfo(packFormatInfo());
        view.setLinkPreview(linkPreview());
        Optional<String> problem = validate();
        view.setValidationMessage(problem.orElse(null));
        view.setCreateEnabled(problem.isEmpty() && !busy);
    }

    private String packFormatInfo() {
        String version = form.minecraftVersion();
        if (version.isBlank()) {
            if (listing == null) {
                return "Loading Minecraft versions…";
            }
            return listing.offline() ? "Offline, and no Minecraft version is cached yet" : "Select a Minecraft version";
        }
        PackFormats known = formats.get(version);
        String offline = listing != null && listing.offline() ? " (offline: cached versions only)" : "";
        if (known != null) {
            return "Data pack " + known.data() + " · resource pack " + known.resource() + offline;
        }
        if (formatErrors.containsKey(version)) {
            return "Could not read the pack format: " + formatErrors.get(version);
        }
        return "Reading the pack format from the " + version + " server jar…";
    }

    private List<String> linkPreview() {
        if (!form.linkWorld() || worldProblem().isPresent()) {
            return List.of();
        }
        Path world = Path.of(form.worldPath());
        List<String> lines = new ArrayList<>();
        lines.add("Data pack → " + MinecraftWorlds.datapacksDirectory(world).resolve(form.name()));
        if (form.resourcePack()) {
            MinecraftWorlds.resourcepacksDirectory(world)
                    .ifPresent(dir -> lines.add("Resource pack → " + dir.resolve(form.name())));
        }
        return lines;
    }

    private Optional<String> validate() {
        Optional<String> nameProblem = ProjectNames.folderNameProblem(form.name());
        if (nameProblem.isPresent()) {
            return nameProblem;
        }
        if (form.location().isBlank()) {
            return Optional.of("Choose a location for the project");
        }
        Optional<Path> root = projectRoot();
        if (root.isEmpty()) {
            return Optional.of("Location is not a valid path");
        }
        if (Files.isRegularFile(root.get()) || Files.isDirectory(root.get()) && !isEmptyDirectory(root.get())) {
            return Optional.of(root.get() + " already exists and is not empty");
        }
        if (form.namespace().isBlank()) {
            return Optional.of("Namespace is required");
        }
        if (!ProjectNames.isValidNamespace(form.namespace())) {
            return Optional.of("Namespace may only contain a-z, 0-9, _, - and .");
        }
        String version = form.minecraftVersion();
        if (version.isBlank()) {
            return Optional.of("Select a Minecraft version");
        }
        if (!formats.containsKey(version)) {
            return Optional.of(formatErrors.containsKey(version)
                    ? "The pack format of " + version + " is unknown"
                    : "Waiting for the pack format of " + version + "…");
        }
        if (form.linkWorld()) {
            return worldProblem();
        }
        return Optional.empty();
    }

    private Optional<String> worldProblem() {
        if (form.worldPath().isBlank()) {
            return Optional.of("Choose a test world");
        }
        Path world;
        try {
            world = Path.of(form.worldPath());
        } catch (InvalidPathException e) {
            return Optional.of("Test world is not a valid path");
        }
        if (!MinecraftWorlds.isWorld(world)) {
            return Optional.of(world + " is not a Minecraft world (it has no level.dat)");
        }
        if (ProjectNames.folderNameProblem(form.name()).isPresent()) {
            return Optional.of("Choose a valid project name");
        }
        Path datapackLink = MinecraftWorlds.datapacksDirectory(world).resolve(form.name());
        if (Files.exists(datapackLink, LinkOption.NOFOLLOW_LINKS)) {
            return Optional.of(datapackLink + " already exists");
        }
        if (form.resourcePack()) {
            Optional<Path> resourcepacks = MinecraftWorlds.resourcepacksDirectory(world);
            if (resourcepacks.isEmpty()) {
                return Optional.of("Cannot find the resourcepacks folder: the world is not inside a saves folder");
            }
            Path resourcepackLink = resourcepacks.get().resolve(form.name());
            if (Files.exists(resourcepackLink, LinkOption.NOFOLLOW_LINKS)) {
                return Optional.of(resourcepackLink + " already exists");
            }
        }
        return Optional.empty();
    }

    private Optional<Path> projectRoot() {
        if (form.location().isBlank() || ProjectNames.folderNameProblem(form.name()).isPresent()) {
            return Optional.empty();
        }
        try {
            return Optional.of(Path.of(form.location()).toAbsolutePath().normalize().resolve(form.name()));
        } catch (InvalidPathException e) {
            return Optional.empty();
        }
    }

    private static boolean isEmptyDirectory(Path dir) {
        try (Stream<Path> entries = Files.list(dir)) {
            return entries.findAny().isEmpty();
        } catch (IOException e) {
            return false;
        }
    }
}
