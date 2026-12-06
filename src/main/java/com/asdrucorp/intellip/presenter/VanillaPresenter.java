package com.asdrucorp.intellip.presenter;

import com.asdrucorp.intellip.minecraft.VanillaFiles;
import com.asdrucorp.intellip.minecraft.VanillaFilesChangedEvent;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;

/**
 * Drives the {@link VanillaView}: browses the active Minecraft version's vanilla packs ({@link VanillaFiles}, from
 * {@link VanillaFilesChangedEvent}) one folder at a time, so the tens of thousands of names never all become rows.
 * Opening a file reads it out of its jar off the UI thread and hands it to the {@link Host}, which opens it in a
 * read-only tab.
 */
@Component
public class VanillaPresenter implements VanillaView.Listener {

    /** Where opened files go. Called on the UI thread. */
    public interface Host {
        void openFile(Path file);

        void showStatus(String message, boolean busy);
    }

    /** The most files a filter lists. */
    static final int MAX_RESULTS = 500;

    private final UiExecutor ui;
    private final Executor worker;

    private volatile VanillaFiles files = VanillaFiles.NONE;
    private VanillaView view;
    private Host host;
    private String query = "";

    @Autowired
    public VanillaPresenter(UiExecutor ui) {
        this(ui, Executors.newSingleThreadExecutor(Thread.ofPlatform().name("vanilla-files").daemon(true).factory()));
    }

    VanillaPresenter(UiExecutor ui, Executor worker) {
        this.ui = ui;
        this.worker = worker;
    }

    /** The active version's vanilla files ({@link VanillaFiles#NONE} before one is loaded). */
    public VanillaFiles files() {
        return files;
    }

    /** Binds the view. Must be called on the UI thread. */
    public void attach(VanillaView view, Host host) {
        this.view = view;
        this.host = host;
        view.setListener(this);
        show();
    }

    @EventListener
    public void onVanillaFilesChanged(VanillaFilesChangedEvent event) {
        files = event.files();
        if (view != null) {
            ui.execute(this::show);
        }
    }

    private void show() {
        VanillaFiles current = files;
        if (current.isEmpty()) {
            view.showEmpty(current.version() == null
                    ? "The vanilla files show once a Minecraft version is loaded."
                    : "Minecraft " + current.version() + " has no cached jars to read vanilla files from.");
            return;
        }
        view.setVersion("Minecraft " + current.version(),
                current.size() + " vanilla files: data/ of the server jar, assets/ of the client jar (read-only)");
        view.setChildren("", current.children(""));
        onFilterChanged(query);
    }

    @Override
    public void onExpanded(String folder) {
        view.setChildren(folder, files.children(folder));
    }

    @Override
    public void onFilterChanged(String newQuery) {
        query = newQuery == null ? "" : newQuery;
        if (query.isBlank() || files.isEmpty()) {
            view.showTree();
            return;
        }
        List<VanillaFiles.Entry> results = files.search(query, MAX_RESULTS + 1);
        String summary = results.isEmpty() ? "No vanilla file matches"
                : results.size() > MAX_RESULTS ? "First " + MAX_RESULTS + " matches"
                : results.size() == 1 ? "1 match" : results.size() + " matches";
        view.showResults(results.subList(0, Math.min(results.size(), MAX_RESULTS)), summary);
    }

    /**
     * Opens the vanilla file {@code path} ({@code data/minecraft/recipe/stick.json}) read-only, as clicking it in the tree
     * would: for links to vanilla targets. False, and nothing happens, when the active version has no such file.
     */
    public boolean open(String path) {
        if (!files.contains(path)) {
            return false;
        }
        onOpenRequested(path);
        return true;
    }

    @Override
    public void onOpenRequested(String path) {
        VanillaFiles current = files;
        host.showStatus("Reading " + path + " from the Minecraft " + current.version() + " jar…", true);
        worker.execute(() -> {
            try {
                Path file = current.extract(path);
                ui.execute(() -> {
                    host.showStatus("Opened vanilla " + path + " (read-only)", false);
                    host.openFile(file);
                });
            } catch (IOException | RuntimeException e) {
                ui.execute(() -> host.showStatus("Cannot open " + path + ": " + e.getMessage(), false));
            }
        });
    }
}
