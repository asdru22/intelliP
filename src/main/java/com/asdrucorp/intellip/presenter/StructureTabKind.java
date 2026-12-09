package com.asdrucorp.intellip.presenter;

import com.asdrucorp.intellip.minecraft.VanillaFiles;
import com.asdrucorp.intellip.minecraft.VanillaFilesChangedEvent;
import com.asdrucorp.intellip.project.Workspace;
import com.asdrucorp.intellip.structure.AssetSource;
import com.asdrucorp.intellip.structure.NbtIo;
import org.springframework.context.event.EventListener;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * {@code .nbt} files open in a structure preview ({@link StructurePresenter}, one per tab), never edited. Block models
 * and textures come from the project's resource packs, then the active version's client jar; a new version's jars
 * ({@link VanillaFilesChangedEvent}) reload every preview. Tabs offer Copy from World when the project's test world
 * has a structure that copies onto their file.
 */
@Component
@Order(300)
public class StructureTabKind implements TabKind {

    private final StructurePresenter.Factory structures;
    private final StatusSink status;
    private final Workspace workspace;
    private final UiExecutor ui;
    /** Where an open preview's file is now. */
    private record Location(Path file, boolean deleted) {
    }

    /** The open previews and their files. */
    private final Map<StructurePresenter, Location> open = new ConcurrentHashMap<>();
    private volatile VanillaFiles vanilla = VanillaFiles.NONE;

    public StructureTabKind(StructurePresenter.Factory structures, StatusSink status, Workspace workspace,
                            UiExecutor ui) {
        this.structures = structures;
        this.status = status;
        this.workspace = workspace;
        this.ui = ui;
    }

    @Override
    public boolean accepts(Path file) {
        return NbtIo.isNbt(file);
    }

    @Override
    public OpenedTab open(EditorTabsView tabs, int index, Path file, boolean readOnly) throws IOException {
        StructureView preview = tabs.addTab(index, TabKind.nameOf(file), null, StructureView.class);
        StructurePresenter structure;
        try {
            structure = structures.create(preview, this::assets, status::show);
        } catch (IOException | RuntimeException e) {
            throw TabKind.failed(tabs, preview, e);
        }
        structure.setWorldSource(() -> workspace.worldStructures(workspace.structureRules()));
        structure.open(file);
        open.put(structure, new Location(file, false));
        return new OpenedTab() {
            @Override
            public TabView view() {
                return preview;
            }

            @Override
            public boolean edited() {
                return false;
            }

            @Override
            public void reloadIfChanged(Path current) {
                structure.reloadIfChanged(current);
            }

            @Override
            public void fileChanged(Path current, boolean deleted) {
                open.replace(structure, new Location(current, deleted));
            }

            @Override
            public void dispose() {
                open.remove(structure);
                structure.dispose();
            }
        };
    }

    /** Where previews read block models and textures: the project's resource packs, then the client jar. */
    private AssetSource assets() throws IOException {
        List<AssetSource> sources = new ArrayList<>();
        sources.add(AssetSource.folders(workspace.resourcePacks()));
        Optional<Path> clientJar = vanilla.clientJar();
        if (clientJar.isPresent()) {
            sources.add(AssetSource.jar(clientJar.get()));
        }
        return AssetSource.chain(sources);
    }

    /** Another version's jars: previews read their block models and textures again. */
    @EventListener
    public void onVanillaFilesChanged(VanillaFilesChangedEvent event) {
        vanilla = event.files();
        ui.execute(() -> open.forEach((structure, location) -> {
            if (!location.deleted()) {
                structure.open(location.file());
            }
        }));
    }
}
