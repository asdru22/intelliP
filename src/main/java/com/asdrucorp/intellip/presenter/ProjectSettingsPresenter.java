package com.asdrucorp.intellip.presenter;

import com.asdrucorp.intellip.IntelliPProperties;
import com.asdrucorp.intellip.project.DataPackScanner;
import com.asdrucorp.intellip.project.GameVersionSelector;
import com.asdrucorp.intellip.project.MinecraftWorld;
import com.asdrucorp.intellip.project.MinecraftWorlds;
import com.asdrucorp.intellip.project.PackFolder;
import com.asdrucorp.intellip.project.PackFormats;
import com.asdrucorp.intellip.project.PackMcmeta;
import com.asdrucorp.intellip.project.PackVersion;
import com.asdrucorp.intellip.project.ProjectSettings;
import com.asdrucorp.intellip.project.ProjectSettingsStore;
import com.asdrucorp.intellip.project.VersionCatalog;
import com.asdrucorp.intellip.project.WorldLinker;
import com.asdrucorp.intellip.project.ProjectOpenedEvent;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.Executor;

/**
 * Drives the Project page of the Settings tab, and owns the open project's {@link ProjectSettings}
 * ({@code .intellip/project.json}): the Minecraft version whose grammar the IDE loads for it, and the test world its
 * packs are linked into. Changes apply at once and are saved. Picking a version loads its grammar
 * ({@link GameVersionSelector}) and shows which {@code pack.mcmeta} files declare another format, which Update
 * pack.mcmeta rewrites.
 *
 * <p>State is touched on the UI thread; disk and network work runs in the background and comes back through the
 * {@link UiExecutor}, dropped if another project was opened meanwhile.
 */
@Component
public class ProjectSettingsPresenter implements ProjectSettingsView.Listener {

    private final ProjectSettingsStore store;
    private final VersionCatalog catalog;
    private final MinecraftWorlds worlds;
    private final WorldLinker linker;
    private final GameVersionSelector versions;
    private final UiExecutor ui;
    private final Executor background;
    private final String defaultVersion;

    private final Map<String, PackFormats> formats = new HashMap<>();
    private ProjectSettingsView view;
    /** The editor's open documents, so pack.mcmeta files open in a tab are changed through it. */
    private OpenDocuments documents = new OpenDocuments() {
        @Override
        public Optional<String> text(Path file) {
            return Optional.empty();
        }

        @Override
        public boolean replaceText(Path file, String text) {
            return false;
        }
    };
    private Path root;
    private ProjectSettings settings = ProjectSettings.NONE;
    private VersionCatalog.Listing listing;
    private boolean loadingVersions;
    private boolean includeSnapshots;
    private List<PackFolder> packs = List.of();
    private Map<Path, Optional<PackVersion>> packFormats = Map.of();
    private List<MinecraftWorld> foundWorlds = List.of();
    private List<WorldLinker.PlannedLink> links = List.of();
    private boolean busy;
    /** Bumped when another project opens: background results for an older one are dropped. */
    private int session;

    @Autowired
    public ProjectSettingsPresenter(VersionCatalog catalog, MinecraftWorlds worlds, WorldLinker linker,
                                    GameVersionSelector versions, ProjectSettingsStore store, UiExecutor ui,
                                    IntelliPProperties properties, @Qualifier(Workers.BACKGROUND) Executor background) {
        this(catalog, worlds, linker, versions, store, ui, background,
                properties.minecraft().version());
    }

    ProjectSettingsPresenter(VersionCatalog catalog, MinecraftWorlds worlds, WorldLinker linker,
                             GameVersionSelector versions, ProjectSettingsStore store, UiExecutor ui, Executor background,
                             String defaultVersion) {
        this.store = store;
        this.catalog = catalog;
        this.worlds = worlds;
        this.linker = linker;
        this.versions = versions;
        this.ui = ui;
        this.background = background;
        this.defaultVersion = defaultVersion;
    }

    /** Binds the page. Must be called on the UI thread. */
    public void attach(ProjectSettingsView view, OpenDocuments documents) {
        this.view = view;
        this.documents = documents;
        view.setListener(this);
        show();
    }

    @EventListener
    public void onProjectOpened(ProjectOpenedEvent event) {
        projectOpened(event.root());
    }

    /**
     * A folder was opened ({@code null}: none): reads its settings, loads the grammar of its version and refreshes the
     * page.
     */
    public void projectOpened(Path folder) {
        session++;
        root = folder;
        settings = folder == null ? ProjectSettings.NONE : store.load(folder);
        packs = List.of();
        packFormats = Map.of();
        links = List.of();
        busy = false;
        versions.select(settings.minecraftVersion());
        show();
        if (folder != null) {
            // However the page gets opened (gear, File menu, page list), its version list is ready.
            loadVersions();
        }
        scan();
    }

    /** Opens the Settings tab on the Project page. */
    public void open() {
        view.open();
        loadVersions();
        if (root != null) {
            scan();
        }
    }

    @Override
    public void onVersionSelected(String versionId) {
        if (root == null) {
            return;
        }
        ProjectSettings changed = settings.withMinecraftVersion(versionId);
        if (Objects.equals(changed.minecraftVersion(), settings.minecraftVersion())) {
            return;
        }
        if (!save(changed)) {
            return;
        }
        versions.select(settings.minecraftVersion());
        view.setMessage(settings.version().map(v -> "Loading the grammar of Minecraft " + v + "…")
                .orElse("Using the default version (" + defaultVersion + ")"), false);
        requestFormats();
        pushPacks();
    }

    @Override
    public void onIncludeSnapshotsChanged(boolean include) {
        includeSnapshots = include;
        pushVersions();
    }

    @Override
    public void onUpdatePackFormatsRequested() {
        Optional<PackFormats> target = targetFormats();
        if (root == null || target.isEmpty()) {
            return;
        }
        List<String> updated = new ArrayList<>();
        List<String> failed = new ArrayList<>();
        for (PackFolder pack : packs) {
            boolean data = pack.kind() == PackFolder.Kind.DATA;
            PackVersion format = data ? target.get().data() : target.get().resource();
            Path file = pack.path().resolve("pack.mcmeta");
            try {
                Optional<String> open = documents.text(file);
                String text = open.isPresent() ? open.get() : Files.readString(file, StandardCharsets.UTF_8);
                if (PackMcmeta.formatOf(text).filter(format::equals).isPresent()) {
                    continue;
                }
                String changed = PackMcmeta.withFormat(text, format, data ? PackFormats.DATA_MIN_MAX_FORMAT_SINCE
                        : PackFormats.RESOURCE_MIN_MAX_FORMAT_SINCE);
                if (!documents.replaceText(file, changed)) {
                    Files.writeString(file, changed, StandardCharsets.UTF_8);
                }
                updated.add(name(pack));
            } catch (IOException | RuntimeException e) {
                failed.add(name(pack) + ": " + e.getMessage());
            }
        }
        if (!failed.isEmpty()) {
            view.setMessage("Could not update " + String.join("; ", failed), true);
        } else {
            view.setMessage(updated.isEmpty() ? "Every pack.mcmeta already has these formats"
                    : "Updated the format of " + String.join(", ", updated), false);
        }
        scan();
    }

    @Override
    public void onWorldSelected(String path) {
        if (root == null) {
            return;
        }
        Path world;
        try {
            world = path == null || path.isBlank() ? null : Path.of(path).toAbsolutePath().normalize();
        } catch (InvalidPathException e) {
            view.setMessage("Not a valid path: " + path, true);
            return;
        }
        if (Objects.equals(world, settings.testWorld())) {
            return;
        }
        if (world != null && !MinecraftWorlds.isWorld(world)) {
            view.setMessage(world + " is not a Minecraft world (it has no level.dat)", true);
            pushWorlds();
            return;
        }
        if (save(settings.withTestWorld(world))) {
            view.setMessage(null, false);
            scan();
        }
    }

    @Override
    public void onLinkRequested() {
        Optional<Path> world = settings.world();
        if (root == null || world.isEmpty() || busy) {
            return;
        }
        run("Linking the packs into " + world.get().getFileName() + "…", () -> linker.link(links, world.get()));
    }

    @Override
    public void onUnlinkRequested() {
        if (root == null || busy) {
            return;
        }
        run("Removing the links…", () -> linker.unlink(links));
    }

    private interface LinkJob {
        WorldLinker.Outcome run() throws InterruptedException;
    }

    /** Runs a link job in the background, then shows what it did and rescans. */
    private void run(String message, LinkJob job) {
        busy = true;
        pushLinks();
        view.setMessage(message, false);
        int current = session;
        background.execute(() -> {
            WorldLinker.Outcome outcome;
            try {
                outcome = job.run();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            } catch (RuntimeException e) {
                outcome = new WorldLinker.Outcome(List.of(), List.of(String.valueOf(e.getMessage())));
            }
            WorldLinker.Outcome done = outcome;
            ui.execute(() -> {
                if (current != session) {
                    return;
                }
                busy = false;
                List<String> parts = new ArrayList<>(done.notes());
                parts.addAll(done.warnings());
                String text = parts.isEmpty() ? "Nothing to do" : String.join("; ", parts);
                view.setMessage(Character.toUpperCase(text.charAt(0)) + text.substring(1), !done.warnings().isEmpty());
                scan();
                if (done.linked()) {
                    view.showWarning(RelaunchWarning.TITLE, RelaunchWarning.MESSAGE);
                }
            });
        });
    }

    private boolean save(ProjectSettings changed) {
        try {
            store.save(root, changed);
            settings = changed;
            return true;
        } catch (IOException | RuntimeException e) {
            view.setMessage("Cannot save " + ProjectSettingsStore.file(root) + ": " + e.getMessage(), true);
            return false;
        }
    }

    /** Lists the packs, their formats, the worlds and the links in the background, then shows them. */
    private void scan() {
        if (root == null || view == null) {
            return;
        }
        int current = session;
        Path folder = root;
        String projectName = projectName();
        Path world = settings.testWorld();
        background.execute(() -> {
            List<PackFolder> found = new ArrayList<>();
            Map<Path, Optional<PackVersion>> declared = new HashMap<>();
            try {
                DataPackScanner.dataPacks(folder).forEach(path -> found.add(new PackFolder(path, PackFolder.Kind.DATA)));
                DataPackScanner.resourcePacks(folder).forEach(path -> found.add(new PackFolder(path, PackFolder.Kind.RESOURCE)));
            } catch (IOException e) {
                // A folder that cannot be listed has no packs to show.
            }
            for (PackFolder pack : found) {
                try {
                    declared.put(pack.path(), PackMcmeta.formatOf(Files.readString(pack.path().resolve("pack.mcmeta"),
                            StandardCharsets.UTF_8)));
                } catch (IOException e) {
                    declared.put(pack.path(), Optional.empty());
                }
            }
            List<MinecraftWorld> listed = worlds.list();
            List<WorldLinker.PlannedLink> planned = world == null ? List.of()
                    : WorldLinker.plan(projectName, found, world);
            ui.execute(() -> {
                if (current != session) {
                    return;
                }
                packs = List.copyOf(found);
                packFormats = declared;
                foundWorlds = listed;
                links = planned;
                requestFormats();
                pushPacks();
                pushWorlds();
                pushLinks();
            });
        });
    }

    private void loadVersions() {
        if (listing != null || loadingVersions) {
            return;
        }
        loadingVersions = true;
        background.execute(() -> {
            try {
                VersionCatalog.Listing loaded = catalog.versions();
                ui.execute(() -> {
                    loadingVersions = false;
                    listing = loaded;
                    pushVersions();
                });
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        });
    }

    /** Reads the chosen version's pack formats in the background (from the cache or the server jar), once. */
    private void requestFormats() {
        Optional<String> version = settings.version();
        if (version.isEmpty() || formats.containsKey(version.get())) {
            return;
        }
        String id = version.get();
        background.execute(() -> {
            try {
                PackFormats read = catalog.packFormats(id);
                ui.execute(() -> {
                    formats.put(id, read);
                    pushPacks();
                });
            } catch (IOException | RuntimeException e) {
                // Unknown formats: the packs are shown without a comparison.
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        });
    }

    private Optional<PackFormats> targetFormats() {
        return settings.version().map(formats::get);
    }

    private void show() {
        if (view == null) {
            return;
        }
        view.setProject(root == null ? null : projectName());
        view.setMessage(null, false);
        pushVersions();
        pushPacks();
        pushWorlds();
        pushLinks();
    }

    private void pushVersions() {
        if (view == null) {
            return;
        }
        List<String> ids = new ArrayList<>();
        if (listing != null) {
            listing.versions().stream()
                    .filter(version -> includeSnapshots || !version.snapshot())
                    .map(VersionCatalog.GameVersion::id)
                    .forEach(ids::add);
        }
        String selected = settings.version().orElse(ProjectSettingsView.DEFAULT_VERSION);
        if (!selected.isEmpty() && !ids.contains(selected)) {
            ids.addFirst(selected);
        }
        view.setVersions(ids, selected, "Default (" + defaultVersion + ")", includeSnapshots);
    }

    private void pushPacks() {
        if (view == null) {
            return;
        }
        Optional<PackFormats> target = targetFormats();
        boolean differs = false;
        List<ProjectSettingsView.Pack> rows = new ArrayList<>();
        for (PackFolder pack : packs) {
            Optional<PackVersion> declared = packFormats.getOrDefault(pack.path(), Optional.empty());
            String note = null;
            if (target.isPresent()) {
                PackVersion expected = pack.kind() == PackFolder.Kind.DATA ? target.get().data() : target.get().resource();
                if (declared.filter(expected::equals).isEmpty()) {
                    differs = true;
                    note = settings.minecraftVersion() + " uses " + expected;
                }
            }
            rows.add(new ProjectSettingsView.Pack(name(pack), pack.kind().toString(),
                    declared.map(PackVersion::toString).orElse("unknown"), note));
        }
        view.setPacks(rows, differs);
    }

    private void pushWorlds() {
        if (view == null) {
            return;
        }
        List<MinecraftWorld> shown = new ArrayList<>(foundWorlds);
        Path world = settings.testWorld();
        if (world != null && shown.stream().noneMatch(found -> sameFolder(found.directory(), world))) {
            Path name = world.getFileName();
            shown.addFirst(new MinecraftWorld(name == null ? world.toString() : name.toString(), world));
        }
        String selected = world == null ? "" : shown.stream().map(MinecraftWorld::directory)
                .filter(dir -> sameFolder(dir, world)).findFirst().orElse(world).toString();
        view.setWorlds(shown, selected);
    }

    private void pushLinks() {
        if (view == null) {
            return;
        }
        List<ProjectSettingsView.Link> rows = links.stream().map(link -> new ProjectSettingsView.Link(name(link.pack()),
                link.link() == null ? "(unknown resourcepacks folder)" : link.link().toString(), switch (link.state()) {
                    case LINKED -> "linked";
                    case MISSING -> "not linked";
                    case TAKEN -> "another folder is there";
                    case NO_FOLDER -> "the world is not in a saves folder";
                }, link.state() == WorldLinker.State.LINKED)).toList();
        boolean canLink = !busy && links.stream().anyMatch(link -> link.state() == WorldLinker.State.MISSING)
                && links.stream().noneMatch(link -> link.state() == WorldLinker.State.TAKEN);
        boolean canUnlink = !busy && links.stream().anyMatch(link -> link.state() == WorldLinker.State.LINKED);
        view.setLinks(rows, canLink, canUnlink);
    }

    private String projectName() {
        Path name = root.getFileName();
        return name == null ? root.toString() : name.toString();
    }

    /** The pack's folder relative to the project ({@code datapack}), or the project's name when it is the pack. */
    private String name(PackFolder pack) {
        if (root != null && pack.path().startsWith(root) && !pack.path().equals(root)) {
            return root.relativize(pack.path()).toString().replace('\\', '/');
        }
        return pack.name();
    }

    private static boolean sameFolder(Path a, Path b) {
        return a.toAbsolutePath().normalize().equals(b.toAbsolutePath().normalize());
    }
}
