package com.asdrucorp.intellip.project;

import com.asdrucorp.intellip.language.DataPackLayout;
import com.asdrucorp.intellip.language.GameData;
import com.google.gson.JsonElement;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * The open project: its folder, its data packs and resource packs (as last scanned), its settings
 * ({@code .intellip/project.json}) and the game data of its Minecraft version. Presenters read the project here instead
 * of asking the main presenter through their own {@code Host}s.
 *
 * <p>{@link #open} publishes a {@link ProjectOpenedEvent}; whoever follows the project (project tree, pack index, git,
 * misode, project settings) listens for it. Thread-safe: the root and the packs are replaced, never changed.
 *
 * <p>Everything else is worked out from {@link #root()}, {@link #dataPacks()}, {@link #resourcePacks()} and
 * {@link #game()}, so a test can override just those.
 */
public class Workspace {

    /** The packs of one scan of {@code root}. */
    private record Packs(Path root, List<Path> dataPacks, List<Path> resourcePacks) {
    }

    private final ProjectSettingsStore settings;
    private final Supplier<GameData> game;
    private final Consumer<Object> events;

    private volatile Path root;
    private volatile Packs packs = new Packs(null, List.of(), List.of());

    /**
     * @param game   the game data of the active Minecraft version
     * @param events publishes the project events (Spring's {@code ApplicationEventPublisher::publishEvent})
     */
    public Workspace(ProjectSettingsStore settings, Supplier<GameData> game, Consumer<Object> events) {
        this.settings = settings;
        this.game = game;
        this.events = events;
    }

    /** Makes {@code folder} the open project and tells everyone that follows it ({@link ProjectOpenedEvent}). */
    public void open(Path folder) {
        Path opened = folder.toAbsolutePath().normalize();
        root = opened;
        packs = new Packs(opened, List.of(), List.of());
        events.accept(new ProjectOpenedEvent(opened));
    }

    /** The open project's folder, absolute and normalized; empty before a project is opened. */
    public Optional<Path> root() {
        return Optional.ofNullable(root);
    }

    /** Takes the packs a scan of {@code scanned} found; ignored when another project was opened since. */
    public void packsScanned(Path scanned, List<Path> dataPacks, List<Path> resourcePacks) {
        if (scanned.equals(root)) {
            packs = new Packs(scanned, List.copyOf(dataPacks), List.copyOf(resourcePacks));
        }
    }

    /** The data packs of the open project (folders holding {@code data/}), as last scanned. */
    public List<Path> dataPacks() {
        return packs.dataPacks();
    }

    /** The resource packs of the open project (folders holding {@code assets/}), as last scanned. */
    public List<Path> resourcePacks() {
        return packs.resourcePacks();
    }

    /**
     * The {@code data/} folder new files go to: that of the pack holding {@code near} if there is one, else the first
     * data pack's.
     */
    public Optional<Path> dataFolderFor(Path near) {
        List<Path> data = dataPacks().stream().map(pack -> pack.resolve("data")).toList();
        Path file = near == null ? null : near.toAbsolutePath().normalize();
        return data.stream().filter(folder -> file != null && file.startsWith(folder)).findFirst()
                .or(() -> data.stream().findFirst());
    }

    /**
     * The pack a file near {@code near} belongs in: with {@code data}, the data pack holding it, else the first; else the
     * resource pack holding it, else the first.
     */
    public Optional<Path> packFor(boolean data, Path near) {
        if (data) {
            return dataFolderFor(near).map(Path::getParent);
        }
        Path file = near == null ? null : near.toAbsolutePath().normalize();
        List<Path> resource = resourcePacks();
        return resource.stream().filter(pack -> file != null && file.startsWith(pack)).findFirst()
                .or(() -> resource.stream().findFirst());
    }

    /**
     * The file at {@code dataPath} (relative to a pack's {@code data/} folder, as in {@code DocumentLink#path}) in the
     * first data pack of the open project that has it.
     */
    public Optional<Path> resolve(String dataPath) {
        return resolveIn(dataPacks(), "data", dataPath);
    }

    /** The file at {@code assetPath} (relative to a resource pack's {@code assets/} folder) in the open project. */
    public Optional<Path> resolveAsset(String assetPath) {
        return resolveIn(resourcePacks(), "assets", assetPath);
    }

    private static Optional<Path> resolveIn(List<Path> packs, String folder, String path) {
        for (Path pack : packs) {
            Path base = pack.resolve(folder);
            Path file = base.resolve(path).normalize();
            if (file.startsWith(base) && Files.isRegularFile(file)) {
                return Optional.of(file);
            }
        }
        return Optional.empty();
    }

    /** The version, registries, translation keys and data pack layout of the active Minecraft version. */
    public GameData game() {
        return game.get();
    }

    /** The folder below {@code data/<ns>/} that holds structures in the active version. */
    public String structureFolder() {
        String folder = game().dataPackLayout().kind(DataPackLayout.STRUCTURE).folder();
        return folder == null ? DataPackLayout.STRUCTURE : folder;
    }

    /** The open project's settings; {@link ProjectSettings#NONE} without a project. */
    public ProjectSettings settings() {
        Path current = root().orElse(null);
        return current == null ? ProjectSettings.NONE : settings.load(current);
    }

    /** The open project's test world, as saved in its settings. */
    public Optional<Path> testWorld() {
        Path current = root().orElse(null);
        return current == null ? Optional.empty() : settings.load(current).world();
    }

    /** The default loot functions of Tools → New Item…; empty without a project. */
    public List<JsonElement> itemModifiers() {
        Path current = root().orElse(null);
        return current == null ? List.of() : settings.itemModifiers(current);
    }

    /** Saves the default loot functions of New Item…; nothing without a project. */
    public void saveItemModifiers(List<JsonElement> functions) throws IOException {
        Path current = root().orElse(null);
        if (current != null) {
            settings.saveItemModifiers(current, functions);
        }
    }

    /** The rules of Tools → Copy Structures from World…; empty without a project. */
    public List<WorldStructures.Rule> structureRules() {
        Path current = root().orElse(null);
        return current == null ? List.of() : settings.structureRules(current);
    }

    /** Saves the rules of Copy Structures from World…; nothing without a project. */
    public void saveStructureRules(List<WorldStructures.Rule> rules) throws IOException {
        Path current = root().orElse(null);
        if (current != null) {
            settings.saveStructureRules(current, rules);
        }
    }

    /** Where the test world's structures go with {@code rules}; empty without project or test world. */
    public Optional<WorldStructures.Setup> worldStructures(List<WorldStructures.Rule> rules) {
        Path current = root().orElse(null);
        Optional<Path> world = testWorld();
        if (current == null || world.isEmpty()) {
            return Optional.empty();
        }
        return Optional.of(new WorldStructures.Setup(world.get(), current, dataPacks(), structureFolder(), rules));
    }
}
