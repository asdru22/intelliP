package com.asdrucorp.intellip.presenter;

import com.asdrucorp.intellip.IntelliPProperties;
import com.asdrucorp.intellip.language.DataPackLayout;
import com.asdrucorp.intellip.minecraft.MinecraftDataChangedEvent;
import com.asdrucorp.intellip.misode.JsonSync;
import com.asdrucorp.intellip.misode.MisodeGeneratorSource;
import com.asdrucorp.intellip.misode.MisodeGenerators;
import com.asdrucorp.intellip.misode.PackMirror;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CompletionException;
import java.util.function.BiConsumer;
import java.util.function.Predicate;

/**
 * Drives the {@link MisodeView}: offers misode's generator for the open JSON file and keeps the page and the editor in
 * step, both ways, as if the text were copied over on every change. Each side formats JSON its own way, so the two are
 * compared by meaning: a text that means what was last synced is an echo and goes nowhere. The editor's text goes to
 * the page only while it is valid JSON; misode's edits reach the editor as the smallest edit, so the caret, undo and
 * unchanged formatting survive. The browser engine starts on first use (downloading it the very first time), with
 * progress shown in the misode area and the status bar.
 *
 * <p>The project's packs are mirrored into a misode project ({@link PackMirror}) on every page load, before the page
 * reports ready, so misode knows the project's own resources. Switching files mirrors what changed meanwhile; misode
 * only sees added or removed files after a reload, so only those reload the page.
 */
@Component
public class MisodePresenter implements MisodeView.Listener, EditorPresenter.DocumentObserver {

    private static final Logger log = LoggerFactory.getLogger(MisodePresenter.class);

    /** The editor document the page mirrors. */
    public interface Document {
        String text();

        /** Replaces the whole text, applied as the smallest edit. */
        void replaceText(String text);
    }

    private enum Engine { STOPPED, STARTING, READY, FAILED }

    private final MisodeGeneratorSource catalog;
    private final BrowserRuntime runtime;
    private final PackMirror.Planner mirror;
    private final UiExecutor ui;
    private final Debouncer push;
    private final String baseUrl;
    private final boolean enabled;

    // Touched on the UI thread only.
    private MisodeView view;
    private Document document;
    private MisodeGenerators generators = MisodeGenerators.EMPTY;
    private String version;
    /** Where data packs of the active version keep each kind of resource. */
    private DataPackLayout layout = DataPackLayout.DEFAULT;
    private String filePath;
    private MisodeGenerators.Generator generator;
    private MisodeView.Mode mode = MisodeView.Mode.TEXT;
    private Engine engine = Engine.STOPPED;
    private String engineFailure;
    private String loadedUrl;
    private boolean pageReady;
    /** The JSON value both sides show, as far as we know; null before the first sync. */
    private JsonElement synced;
    /** The project folder mirrored into misode, or null. */
    private Path projectFolder;
    /** Counts page loads, so a mirror planned for an earlier page is dropped. */
    private int pageGeneration;
    /** The stamps misode holds for the current page's mirror root; null before the page reported them. */
    private Map<String, String> mirrored;
    private BiConsumer<String, Boolean> statusObserver = (message, busy) -> { };
    /** Files another editor (Blockbench) owns: misode offers no generator for them. */
    private Predicate<Path> claimed = file -> false;

    // Progress throttling, touched on the engine's thread.
    private BrowserRuntime.Stage lastStage;
    private int lastPercent = Integer.MIN_VALUE;

    @Autowired
    public MisodePresenter(MisodeGeneratorSource catalog, BrowserRuntime runtime, PackMirror.Planner mirror,
                           UiExecutor ui, IntelliPProperties properties) {
        this(catalog, runtime, mirror, ui, Debouncer.delayed(Duration.ofMillis(300), "misode-sync"),
                properties.misode().url(), properties.misode().enabled());
    }

    MisodePresenter(MisodeGeneratorSource catalog, BrowserRuntime runtime, PackMirror.Planner mirror, UiExecutor ui,
                    Debouncer push, String baseUrl, boolean enabled) {
        this.catalog = catalog;
        this.runtime = runtime;
        this.mirror = mirror;
        this.ui = ui;
        this.push = push;
        this.baseUrl = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
        this.enabled = enabled;
    }

    /** Binds the view and the document it mirrors. Must be called on the UI thread. */
    public void attach(MisodeView view, Document document) {
        this.view = view;
        this.document = document;
        view.setListener(this);
        view.setModeSwitch(false, null);
        view.showMode(MisodeView.Mode.TEXT);
        if (enabled) {
            catalog.generators().thenAccept(loaded -> ui.execute(() -> {
                generators = loaded;
                refresh();
            }));
        }
    }

    /** Receives progress and problems for the status bar ({@code busy} shows its progress indicator). */
    public void setStatusObserver(BiConsumer<String, Boolean> observer) {
        this.statusObserver = observer;
    }

    /** Files misode leaves to another editor, such as models, which Blockbench edits. Set before {@link #attach}. */
    public void setClaimedFiles(Predicate<Path> claimed) {
        this.claimed = claimed;
    }

    /** The project folder whose packs misode should know; null for none. Must be called on the UI thread. */
    public void setProject(Path folder) {
        if (Objects.equals(folder, projectFolder)) {
            return;
        }
        projectFolder = folder;
        // The next page mirrors the new project; reload the one on screen.
        loadedUrl = null;
        if (view != null && generator != null && mode != MisodeView.Mode.TEXT && engine == Engine.READY) {
            load();
        }
    }

    @Override
    public void documentOpened(Path file, String text) {
        filePath = file == null ? null : file.toString();
        refresh();
    }

    @Override
    public void textChanged(String text) {
        if (pageReady && mode != MisodeView.Mode.TEXT) {
            push.submit(() -> ui.execute(this::pushText));
        }
    }

    @EventListener
    public void onMinecraftDataChanged(MinecraftDataChangedEvent event) {
        ui.execute(() -> {
            version = event.version();
            layout = event.languageSupport().dataPackLayout();
            if (view != null) {
                refresh();
            }
        });
    }

    @Override
    public void onModeSelected(MisodeView.Mode selected) {
        mode = selected;
        view.showMode(selected);
        if (selected != MisodeView.Mode.TEXT && generator != null) {
            show();
        }
    }

    @Override
    public void onPageReady(String text) {
        pageReady = true;
        view.hideProgress();
        synced = JsonSync.parse(text).orElse(null);
        pushText();
    }

    @Override
    public void onPageTextChanged(String text) {
        if (!pageReady) {
            return;
        }
        Optional<JsonElement> value = JsonSync.parse(text);
        if (value.isEmpty() || value.get().equals(synced)) {
            return;
        }
        synced = value.get();
        view.setNotice(null);
        document.replaceText(text);
    }

    @Override
    public void onPageLeft() {
        // Stop syncing; the next file or mode switch loads the right generator again.
        pageReady = false;
        loadedUrl = null;
        synced = null;
        pageGeneration++;
        view.setNotice("Not synced: misode shows another page. Switch to Text and back to return.");
    }

    @Override
    public void onMirrorState(Map<String, String> stamps) {
        int generation = pageGeneration;
        Path folder = projectFolder;
        if (folder == null) {
            mirrored = null;
            view.sendMirror(new PackMirror.Batch(List.of(), List.of()), null, true, false);
            return;
        }
        mirror.plan(folder, stamps, generators.knownVersion(version).orElse(null))
                .whenComplete((plan, error) -> ui.execute(() -> {
                    if (generation != pageGeneration) {
                        return;
                    }
                    if (error != null) {
                        log.warn("Cannot mirror {} into misode", folder, error);
                        statusObserver.accept("misode does not know the project's files: " + error.getMessage(), false);
                        view.sendMirror(new PackMirror.Batch(List.of(), List.of()), null, true, false);
                        return;
                    }
                    apply(plan, true);
                }));
    }

    /** Mirrors what changed since the page was loaded, reloading it only for added or removed files. */
    private void resync() {
        int generation = pageGeneration;
        Path folder = projectFolder;
        Map<String, String> current = mirrored;
        if (folder == null || current == null) {
            return;
        }
        mirror.plan(folder, current, generators.knownVersion(version).orElse(null))
                .whenComplete((plan, error) -> ui.execute(() -> {
                    if (error != null) {
                        log.warn("Cannot mirror {} into misode", folder, error);
                    } else if (generation == pageGeneration && pageReady && !plan.isEmpty()) {
                        apply(plan, false);
                    }
                }));
    }

    /**
     * Sends {@code plan} to the page. During the page's start ({@code starting}) the last batch releases it; later, a
     * plan that adds or removes files reloads the page.
     */
    private void apply(PackMirror.Plan plan, boolean starting) {
        mirrored = plan.stamps();
        boolean reload = plan.structural();
        if (reload && !starting) {
            pageReady = false;
            synced = null;
            pageGeneration++;
            view.showProgress("Updating misode's copy of the project…", -1);
        }
        List<PackMirror.Batch> batches = plan.batches().isEmpty()
                ? List.of(new PackMirror.Batch(List.of(), List.of())) : plan.batches();
        for (int i = 0; i < batches.size(); i++) {
            boolean last = i == batches.size() - 1;
            view.sendMirror(batches.get(i), last ? plan.project() : null, last, last && reload);
        }
    }

    @Override
    public void onPageFailed(String message) {
        pageReady = false;
        loadedUrl = null;
        pageGeneration++;
        view.showMessage("Could not load misode: " + message + ". misode needs an internet connection.");
    }

    /** Re-evaluates which generator, if any, edits the open file. */
    private void refresh() {
        generator = filePath != null && claimed.test(Path.of(filePath))
                ? null : generators.find(filePath, version, layout).orElse(null);
        if (generator == null) {
            view.setModeSwitch(false, null);
            view.showMode(MisodeView.Mode.TEXT);
            return;
        }
        view.setModeSwitch(true, "misode " + generator.id() + " generator");
        view.showMode(mode);
        if (mode != MisodeView.Mode.TEXT) {
            show();
        }
    }

    /** Gets the generator page on screen: starts the engine first if needed. */
    private void show() {
        switch (engine) {
            case STOPPED -> startEngine();
            case STARTING -> { }
            case FAILED -> view.showMessage(engineFailure);
            case READY -> load();
        }
    }

    private void startEngine() {
        engine = Engine.STARTING;
        view.showProgress("Preparing misode…", -1);
        runtime.start(this::progress).whenComplete((ignored, error) -> ui.execute(() -> {
            if (error != null) {
                Throwable cause = error instanceof CompletionException && error.getCause() != null ? error.getCause() : error;
                engine = Engine.FAILED;
                engineFailure = "The browser engine for misode cannot run here: " + cause.getMessage();
                view.showMessage(engineFailure);
                statusObserver.accept(engineFailure, false);
                return;
            }
            engine = Engine.READY;
            statusObserver.accept("Browser engine ready", false);
            if (generator != null && mode != MisodeView.Mode.TEXT) {
                load();
            }
        }));
    }

    private void progress(BrowserRuntime.Stage stage, float percent) {
        int rounded = percent < 0 ? -1 : Math.round(Math.min(percent, 100));
        synchronized (this) {
            if (stage == lastStage && rounded == lastPercent) {
                return;
            }
            lastStage = stage;
            lastPercent = rounded;
        }
        String message = switch (stage) {
            case LOCATING -> "Looking for the browser engine…";
            case DOWNLOADING -> "Downloading the browser engine (first use only)…";
            case EXTRACTING -> "Unpacking the browser engine…";
            case INSTALLING -> "Installing the browser engine…";
            case STARTING -> "Starting the browser engine…";
        };
        ui.execute(() -> {
            view.showProgress(message, rounded);
            statusObserver.accept(rounded >= 0 ? message + " " + rounded + "%" : message, true);
        });
    }

    private void load() {
        String url = url(generator);
        if (url.equals(loadedUrl)) {
            if (pageReady) {
                pushText();
                resync();
            }
            return;
        }
        loadedUrl = url;
        pageReady = false;
        synced = null;
        mirrored = null;
        pageGeneration++;
        view.showProgress("Loading misode…", -1);
        view.setMirrorRoot(projectFolder == null ? null : PackMirror.rootUri(projectFolder));
        view.loadPage(url);
    }

    /** The page of {@code gen}, at the active Minecraft version when misode knows it. */
    String url(MisodeGenerators.Generator gen) {
        return baseUrl + "/" + gen.url() + "/"
                + generators.knownVersion(version).map(known -> "?version=" + known).orElse("");
    }

    /** Sends the editor's text to the page unless it is invalid or already there. A blank file is an empty object. */
    private void pushText() {
        if (!pageReady || generator == null || mode == MisodeView.Mode.TEXT) {
            return;
        }
        String text = document.text();
        boolean blank = text.isBlank();
        Optional<JsonElement> value = blank ? Optional.of(new JsonObject()) : JsonSync.parse(text);
        if (value.isEmpty()) {
            view.setNotice("The JSON has errors: misode shows the last valid version");
            return;
        }
        view.setNotice(null);
        if (value.get().equals(synced)) {
            return;
        }
        synced = value.get();
        view.sendText(blank ? "{}" : text);
    }
}
