package com.asdrucorp.intellip.presenter;

import com.asdrucorp.intellip.pixelart.PngCodec;
import com.asdrucorp.intellip.project.WorldStructures;
import com.asdrucorp.intellip.structure.AssetSource;
import com.asdrucorp.intellip.structure.BlockLibrary;
import com.asdrucorp.intellip.structure.NbtTag;
import com.asdrucorp.intellip.structure.StructureScene;
import com.asdrucorp.intellip.structure.StructureTemplate;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.function.Supplier;

/**
 * Drives one structure tab ({@link StructureView}): reads its {@code .nbt} file ({@link StructureTemplate}) off the UI
 * thread, loads the models and textures of every block state in it ({@link BlockLibrary}, from the project's resource
 * packs and the game's client jar) and hands the view the meshed scene ({@link StructureScene}). Changing the palette
 * or cutting layers meshes again, off the UI thread, without reading anything. Structures are never edited here.
 * Public methods and the view's gestures run on the UI thread.
 */
public final class StructurePresenter implements StructureView.Listener {

    /** Opens where block models and textures are read from; the presenter closes it after loading. */
    @FunctionalInterface
    public interface Assets {
        AssetSource open() throws IOException;
    }

    /** What the editor area does for its structure tabs. */
    public interface Host {
        /** A problem for the status bar. */
        void showMessage(String message);
    }

    /** Makes the presenter of each structure tab. */
    @FunctionalInterface
    public interface Factory {
        /** No structure preview: every structure tab is refused (text-only editors in tests). */
        Factory NONE = (view, assets, host) -> {
            throw new IOException("structures cannot be shown");
        };

        /** Structures read and meshed on {@code background}, textures decoded by {@code codec}. */
        static Factory of(PngCodec codec, Executor background, UiExecutor ui) {
            return (view, assets, host) -> new StructurePresenter(view, assets, codec, background, ui, host);
        }

        StructurePresenter create(StructureView view, Assets assets, Host host) throws IOException;
    }

    private final StructureView view;
    private final Assets assets;
    private final PngCodec codec;
    private final Executor background;
    private final UiExecutor ui;
    private final Host host;

    private StructureTemplate structure;
    private BlockLibrary library;
    private int palette;
    private int maxY;
    /** Size and modification time of the file as read, to notice when it changes on disk. */
    private Stamp stamp;
    /** Counts loads and re-meshes, so a slow result of an older one is dropped. */
    private final Latest loads = new Latest();
    private boolean disposed;
    /** Where structures saved in the test world go, asked on the UI thread; empty without project or world. */
    private Supplier<Optional<WorldStructures.Setup>> world = Optional::empty;
    /** The world structure that copies onto the open file, if any. */
    private WorldStructures.Copy worldCopy;
    private Path file;
    /** Counts world lookups, so a slow one of an older file is dropped. */
    private final Latest worldLookups = new Latest();

    public StructurePresenter(StructureView view, Assets assets, PngCodec codec, Executor background, UiExecutor ui,
                              Host host) {
        this.view = view;
        this.assets = assets;
        this.codec = codec;
        this.background = background;
        this.ui = ui;
        this.host = host;
        view.setListener(this);
    }

    private record Stamp(long size, long modified) {
        static Stamp of(Path file) {
            try {
                return new Stamp(Files.size(file), Files.getLastModifiedTime(file).toMillis());
            } catch (IOException e) {
                return null;
            }
        }
    }

    private record Loaded(StructureTemplate structure, BlockLibrary library, StructureScene scene) {
    }

    /**
     * Where the test world's saved structures go (Tools → Copy Structures from World…), so the tab offers Copy from
     * World for the one that copies onto its file. Asked on the UI thread whenever the tab opens or shows.
     */
    public void setWorldSource(Supplier<Optional<WorldStructures.Setup>> world) {
        this.world = world;
    }

    /** Reads {@code file} (off the UI thread) and shows it from the usual angle. */
    public void open(Path file) {
        this.file = file;
        checkWorld(file);
        int current = loads.next();
        stamp = Stamp.of(file);
        view.showLoading("Reading " + file.getFileName() + "…");
        background.execute(() -> {
            Loaded loaded;
            try {
                StructureTemplate read = StructureTemplate.read(file);
                if (read.size().x() <= 0 || read.size().y() <= 0 || read.size().z() <= 0) {
                    throw new IOException("not a structure file (no size)");
                }
                Set<StructureTemplate.BlockState> states = new LinkedHashSet<>();
                read.palettes().forEach(states::addAll);
                BlockLibrary blocks;
                try (AssetSource source = assets.open()) {
                    blocks = BlockLibrary.load(states, source, codec);
                }
                loaded = new Loaded(read, blocks, StructureScene.of(read, 0, read.size().y() - 1, blocks));
            } catch (IOException | RuntimeException e) {
                String message = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
                ui.execute(() -> {
                    if (loads.isCurrent(current) && !disposed) {
                        view.showError("Cannot show " + file.getFileName() + ": " + message);
                    }
                });
                return;
            }
            ui.execute(() -> loaded(current, loaded));
        });
    }

    private void loaded(int current, Loaded loaded) {
        if (!loads.isCurrent(current) || disposed) {
            return;
        }
        structure = loaded.structure();
        library = loaded.library();
        palette = 0;
        maxY = structure.size().y() - 1;
        view.setPalettes(structure.palettes().size(), palette);
        view.setLayers(structure.size().y(), maxY);
        view.showDetails(details(structure, library));
        view.showHovered("");
        view.showStructure(loaded.scene(), true);
        if (library.missing() > 0) {
            host.showMessage(library.missing() + " block states of " + structure.size().x() + "×"
                    + structure.size().y() + "×" + structure.size().z() + " structure have no model (shown magenta)");
        }
    }

    static String details(StructureTemplate structure, BlockLibrary library) {
        StructureTemplate.Size size = structure.size();
        long blocks = structure.blocks().stream()
                .filter(block -> {
                    StructureTemplate.BlockState state = structure.stateOf(block, 0);
                    return state != null && !state.isAir();
                }).count();
        List<String> parts = new ArrayList<>();
        parts.add(size.x() + " × " + size.y() + " × " + size.z());
        parts.add(count(blocks, "block"));
        parts.add(count(structure.palette().size(), "block state"));
        if (structure.palettes().size() > 1) {
            parts.add(count(structure.palettes().size(), "palette"));
        }
        parts.add(count(structure.entities().size(), "entity", "entities"));
        if (structure.dataVersion() > 0) {
            parts.add("data version " + structure.dataVersion());
        }
        if (library != null && library.missing() > 0) {
            parts.add(count(library.missing(), "state") + " without model");
        }
        return String.join("  ·  ", parts);
    }

    private static String count(long n, String one) {
        return count(n, one, one + "s");
    }

    private static String count(long n, String one, String many) {
        return n + " " + (n == 1 ? one : many);
    }

    /**
     * Reads the file again if it changed on disk since it was read (saved again by the game, say); else looks again
     * whether the world's copy changed.
     */
    public void reloadIfChanged(Path file) {
        if (!Objects.equals(stamp, Stamp.of(file))) {
            open(file);
        } else {
            this.file = file;
            checkWorld(file);
        }
    }

    /** Finds, off the UI thread, the world structure that copies onto {@code file} and shows the button for it. */
    private void checkWorld(Path file) {
        int current = worldLookups.next();
        Optional<WorldStructures.Setup> setup = world.get();
        if (setup.isEmpty()) {
            worldCopy = null;
            view.setWorldCopy(null, false);
            return;
        }
        background.execute(() -> {
            Optional<WorldStructures.Copy> found;
            try {
                found = setup.get().onto(file);
            } catch (RuntimeException e) {
                found = Optional.empty();
            }
            WorldStructures.Copy copy = found.orElse(null);
            ui.execute(() -> {
                if (!worldLookups.isCurrent(current) || disposed) {
                    return;
                }
                worldCopy = copy;
                if (copy == null) {
                    view.setWorldCopy(null, false);
                } else {
                    String world = setup.get().world().getFileName().toString();
                    view.setWorldCopy(copy.status() == WorldStructures.Status.UP_TO_DATE
                                    ? "Same as " + copy.source().id() + " saved in world " + world
                                    : "Replace this file with " + copy.source().id() + " saved in world " + world,
                            copy.status() != WorldStructures.Status.UP_TO_DATE);
                }
            });
        });
    }

    @Override
    public void onCopyFromWorldRequested() {
        WorldStructures.Copy copy = worldCopy;
        Path target = file;
        if (copy == null || target == null) {
            return;
        }
        view.setWorldCopy("Copying…", false);
        background.execute(() -> {
            String problem;
            try {
                WorldStructures.copy(copy);
                problem = null;
            } catch (IOException | RuntimeException e) {
                problem = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            }
            String failure = problem;
            ui.execute(() -> {
                if (disposed) {
                    return;
                }
                if (failure != null) {
                    host.showMessage("Cannot copy " + copy.source().id() + " from the world: " + failure);
                    checkWorld(target);
                    return;
                }
                host.showMessage("Copied " + copy.source().id() + " from the world");
                open(target);
            });
        });
    }

    /** The tab is closing: results still on their way are dropped. */
    public void dispose() {
        disposed = true;
    }

    @Override
    public void onPaletteChanged(int newPalette) {
        if (structure == null || newPalette == palette || newPalette < 0 || newPalette >= structure.palettes().size()) {
            return;
        }
        palette = newPalette;
        remesh();
    }

    @Override
    public void onLayerChanged(int newMaxY) {
        if (structure == null || newMaxY == maxY) {
            return;
        }
        maxY = Math.clamp(newMaxY, 0, structure.size().y() - 1);
        remesh();
    }

    private void remesh() {
        int current = loads.next();
        StructureTemplate shown = structure;
        BlockLibrary blocks = library;
        int cutPalette = palette;
        int cutY = maxY;
        background.execute(() -> {
            StructureScene scene = StructureScene.of(shown, cutPalette, cutY, blocks);
            ui.execute(() -> {
                if (loads.isCurrent(current) && !disposed) {
                    view.showStructure(scene, false);
                }
            });
        });
    }

    @Override
    public void onBlockHovered(int index) {
        if (structure == null || index < 0 || index >= structure.blocks().size()) {
            view.showHovered("");
            return;
        }
        view.showHovered(describe(structure, structure.blocks().get(index), palette));
    }

    /** {@code minecraft:chest[facing=north] at 1 0 2 · loot table minecraft:chests/igloo_chest}. */
    static String describe(StructureTemplate structure, StructureTemplate.Block block, int palette) {
        StructureTemplate.BlockState state = structure.stateOf(block, palette);
        StringBuilder text = new StringBuilder(state == null ? "unknown state " + block.state() : state.toString())
                .append(" at ").append(block.x()).append(' ').append(block.y()).append(' ').append(block.z());
        NbtTag.CompoundTag nbt = block.nbt();
        if (nbt != null) {
            appendIf(text, "loot table", nbt.string("LootTable", null));
            appendIf(text, "pool", nbt.string("pool", null));
            appendIf(text, "name", nbt.string("name", null));
            appendIf(text, "target", nbt.string("target", null));
            appendIf(text, "turns into", nbt.string("final_state", null));
            appendIf(text, "metadata", nbt.string("metadata", null));
        }
        return text.toString();
    }

    private static void appendIf(StringBuilder text, String label, String value) {
        if (value != null && !value.isEmpty()) {
            text.append("  ·  ").append(label).append(' ').append(value);
        }
    }
}
