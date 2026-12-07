package com.asdrucorp.intellip.presenter;

import com.asdrucorp.intellip.project.DataPackScanner;
import com.asdrucorp.intellip.project.FileWatcher;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

/**
 * Keeps the list of the open project's data pack files current, so completion can suggest the project's own
 * functions, advancements, loot tables, predicates, tags and so on. Scans run off the UI thread and are repeated when
 * a file below a pack's {@code data/} folder is created, deleted or renamed, in the IDE or anywhere else. Only names
 * matter, so edits to a file's contents do not rescan.
 *
 * <p>Results go to the listener on the UI thread, and only when the list changed.
 */
@Component
public class DataPackIndexer implements AutoCloseable {

    private static final Logger log = LoggerFactory.getLogger(DataPackIndexer.class);

    private final DataPackScanner scanner;
    private final FileWatcher.Factory watchers;
    private final UiExecutor ui;
    private final Debouncer scans;

    private volatile Consumer<List<String>> listener = files -> { };
    private volatile Consumer<List<String>> assetListener = files -> { };
    private volatile BiConsumer<List<Path>, List<String>> scanListener = (dataPacks, files) -> { };
    private volatile Path root;
    /** The data packs of the last scan of {@link #root}. */
    private volatile List<Path> packs = List.of();
    /** The resource packs of the last scan of {@link #root}. */
    private volatile List<Path> resourcePacks = List.of();
    /** Touched only by scans, which the debouncer runs one at a time. */
    private FileWatcher watcher;
    private Path watchedRoot;
    /** The files last sent to the listener for {@link #watchedRoot}; null when nothing was sent yet. */
    private List<String> published;
    /** The asset files last sent to the asset listener; null when nothing was sent yet. */
    private List<String> publishedAssets;

    @Autowired
    public DataPackIndexer(DataPackScanner scanner, FileWatcher.Factory watchers, UiExecutor ui) {
        this(scanner, watchers, ui, Debouncer.delayed(Duration.ofMillis(300), "data-pack-index"));
    }

    DataPackIndexer(DataPackScanner scanner, FileWatcher.Factory watchers, UiExecutor ui, Debouncer scans) {
        this.scanner = scanner;
        this.watchers = watchers;
        this.ui = ui;
        this.scans = scans;
    }

    /** Receives the files below the project's {@code data/} folders (see {@code DataPackScanner.Result.files}). */
    public void setListener(Consumer<List<String>> listener) {
        this.listener = listener;
    }

    /**
     * Receives the files below the project's resource pack {@code assets/} folders (see
     * {@code DataPackScanner.Result.assetFiles}), on the UI thread and only when they changed.
     */
    public void setAssetListener(Consumer<List<String>> assetListener) {
        this.assetListener = assetListener;
    }

    /**
     * Receives the data packs and their files (see {@code DataPackScanner.Result.files}) after <em>every</em> scan, changed
     * or not, on the scanning thread: a scan also means something below the packs changed, which can be a file's contents.
     */
    public void setScanListener(BiConsumer<List<Path>, List<String>> scanListener) {
        this.scanListener = scanListener;
    }

    /** Indexes the project in {@code folder} and follows its changes. */
    public void open(Path folder) {
        root = folder.toAbsolutePath().normalize();
        packs = List.of();
        resourcePacks = List.of();
        refresh();
    }

    /** Scans the open project again, for example after a change the watcher cannot see. */
    public void refresh() {
        scans.submit(this::scan);
    }

    private void scan() {
        Path current = root;
        if (current == null) {
            return;
        }
        DataPackScanner.Result result;
        try {
            result = scanner.scan(current);
        } catch (IOException e) {
            log.warn("Cannot index the data packs in {}", current, e);
            result = new DataPackScanner.Result(List.of(), Set.of(current), List.of());
        }
        if (!current.equals(root)) {
            return;
        }
        packs = result.packs();
        resourcePacks = result.resourcePacks();
        follow(current, result.directories());
        scanListener.accept(result.packs(), result.files());
        List<String> assets = result.assetFiles();
        if (!assets.equals(publishedAssets)) {
            publishedAssets = assets;
            Consumer<List<String>> target = assetListener;
            ui.execute(() -> {
                if (current.equals(root)) {
                    target.accept(assets);
                }
            });
        }
        List<String> files = result.files();
        if (files.equals(published)) {
            return;
        }
        published = files;
        Consumer<List<String>> target = listener;
        ui.execute(() -> {
            if (current.equals(root)) {
                target.accept(files);
            }
        });
    }

    /**
     * The file at {@code dataPath} (relative to a pack's {@code data/} folder, as in {@code DocumentLink#path}) in the
     * first data pack of the open project that has it.
     */
    public Optional<Path> resolve(String dataPath) {
        for (Path pack : packs) {
            Path file = pack.resolve("data").resolve(dataPath).normalize();
            if (file.startsWith(pack.resolve("data")) && Files.isRegularFile(file)) {
                return Optional.of(file);
            }
        }
        return Optional.empty();
    }

    /**
     * The {@code data/} folder new files go to: that of the pack holding {@code near} if there is one, else the first
     * data pack's.
     */
    public Optional<Path> dataFolderFor(Path near) {
        Optional<Path> own = packs.stream().map(pack -> pack.resolve("data"))
                .filter(data -> near != null && near.toAbsolutePath().normalize().startsWith(data)).findFirst();
        return own.or(() -> packs.stream().findFirst().map(pack -> pack.resolve("data")));
    }

    /** The data packs of the open project (folders holding {@code data/}), as last scanned. */
    public List<Path> dataPacks() {
        return packs;
    }

    /** The resource packs of the open project (folders holding {@code assets/}), as last scanned. */
    public List<Path> resourcePacks() {
        return resourcePacks;
    }

    /** The file at {@code assetPath} (relative to a resource pack's {@code assets/} folder) in the open project. */
    public Optional<Path> resolveAsset(String assetPath) {
        for (Path pack : resourcePacks) {
            Path file = pack.resolve("assets").resolve(assetPath).normalize();
            if (file.startsWith(pack.resolve("assets")) && Files.isRegularFile(file)) {
                return Optional.of(file);
            }
        }
        return Optional.empty();
    }

    private void follow(Path current, Set<Path> directories) {
        if (!current.equals(watchedRoot)) {
            closeWatcher();
            watchedRoot = current;
            published = null;
            publishedAssets = null;
            try {
                watcher = watchers.start(current, changed -> refresh());
            } catch (IOException e) {
                log.warn("Cannot watch {}: new data pack files will show after the next save", current, e);
            }
        }
        if (watcher != null) {
            directories.forEach(watcher::watch);
        }
    }

    private void closeWatcher() {
        if (watcher != null) {
            watcher.close();
            watcher = null;
        }
    }

    @Override
    public void close() {
        scans.submit(this::closeWatcher);
    }
}
