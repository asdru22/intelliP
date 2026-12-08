package com.asdrucorp.intellip.presenter;

import com.asdrucorp.intellip.minecraft.VanillaFiles;
import com.asdrucorp.intellip.minecraft.VanillaFilesChangedEvent;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import com.asdrucorp.intellip.project.PackFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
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

        /**
         * The project pack whose {@code pack.mcmeta} filters vanilla files out: a data pack for {@code data/}, a
         * resource pack for {@code assets/} (the one holding the open file, else the first). Empty when it has none.
         */
        Optional<Path> packFor(boolean data);

        /** The text of {@code file}'s tab, or empty when it is not open. */
        Optional<String> openText(Path file);

        /** Replaces the text of {@code file}'s tab and saves it; false when it is not open. */
        boolean replaceText(Path file, String text);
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

    @Override
    public void onRemoveRequested(String path, boolean folder) {
        Optional<PackFilter.Target> found = PackFilter.target(path, folder);
        if (found.isEmpty()) {
            host.showStatus("Only files and folders inside a namespace can be removed", false);
            return;
        }
        PackFilter.Target target = found.get();
        String kind = target.data() ? "data pack" : "resource pack";
        Optional<Path> pack = host.packFor(target.data());
        if (pack.isEmpty()) {
            host.showStatus("Cannot remove " + target.display() + ": the project has no " + kind, false);
            return;
        }
        Path mcmeta = pack.get().resolve("pack.mcmeta");
        String text;
        try {
            Optional<String> open = host.openText(mcmeta);
            text = open.isPresent() ? open.get() : Files.readString(mcmeta, StandardCharsets.UTF_8);
        } catch (IOException e) {
            host.showStatus("Cannot read " + mcmeta + ": " + e.getMessage(), false);
            return;
        }
        if (target.removedBy(PackFilter.patterns(text))) {
            host.showStatus(target.display() + " is already removed by the filter of " + mcmeta, false);
            return;
        }
        PackFilter.Pattern pattern = target.pattern();
        String what = target.path().isEmpty() ? "every file of namespace " + target.namespace()
                : target.folder() ? "every file below " + target.display() : target.display();
        if (!view.confirm("Remove from " + kind,
                "Remove " + what + " from the game?\n\nThis adds a filter pattern to "
                        + pack.get().getFileName() + "/pack.mcmeta:\n  namespace: " + pattern.namespace()
                        + (pattern.path() == null ? "" : "\n  path: " + pattern.path())
                        + "\n\nPacks below this one, vanilla included, then lose matching files.")) {
            return;
        }
        String changed;
        try {
            changed = PackFilter.withPattern(text, pattern);
        } catch (RuntimeException e) {
            host.showStatus("Cannot change " + mcmeta + ": " + e.getMessage(), false);
            return;
        }
        if (!host.replaceText(mcmeta, changed)) {
            try {
                Files.writeString(mcmeta, changed, StandardCharsets.UTF_8);
            } catch (IOException e) {
                host.showStatus("Cannot write " + mcmeta + ": " + e.getMessage(), false);
                return;
            }
        }
        host.showStatus("Removed " + target.display() + " through the filter of " + pack.get().getFileName()
                + "/pack.mcmeta", false);
    }
}
