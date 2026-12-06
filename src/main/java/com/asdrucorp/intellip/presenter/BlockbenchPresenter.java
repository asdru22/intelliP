package com.asdrucorp.intellip.presenter;

import com.asdrucorp.intellip.IntelliPProperties;
import com.asdrucorp.intellip.blockbench.ModelTextures;
import com.asdrucorp.intellip.misode.JsonSync;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CompletionException;

/**
 * Drives the {@link BlockbenchView}: offers Blockbench for resource pack models ({@code assets/<ns>/models/**.json})
 * and keeps the model in Blockbench and the editor's text in step, both ways. Opening a model opens it in Blockbench
 * with the textures it names, read from the project's resource packs; textures painted in Blockbench are written back
 * to their PNG files. Textures themselves get no Blockbench switch.
 *
 * <p>Blockbench writes a model its own way (adding a credit, dropping defaults), so what it holds right after loading
 * is a baseline that never reaches the file: only edits made in Blockbench do, as the smallest edit. The editor's text
 * reloads the model in Blockbench when it means something else than what either side last showed, and only while it
 * is valid JSON. The browser engine is the one misode uses, started on first use.
 */
@Component
public class BlockbenchPresenter implements BlockbenchView.Listener, EditorPresenter.DocumentObserver {

    private static final Logger log = LoggerFactory.getLogger(BlockbenchPresenter.class);

    /** The editor document Blockbench mirrors. */
    public interface Document {
        String text();

        /** Replaces the whole text, applied as the smallest edit. */
        void replaceText(String text);
    }

    /** What the presenter needs from the rest of the IDE. */
    public interface Host {
        /** The project's resource packs (folders holding {@code assets/}), searched for textures. */
        List<Path> resourcePacks();

        /** Saves the open document. */
        void save();

        /** A line in the status bar; {@code busy} shows its progress indicator. */
        void showStatus(String message, boolean busy);
    }

    private enum Engine { STOPPED, STARTING, READY, FAILED }

    private final BrowserRuntime runtime;
    private final ModelTextures.Store textures;
    private final UiExecutor ui;
    private final Debouncer push;
    private final String url;
    private final boolean enabled;

    // Touched on the UI thread only.
    private BlockbenchView view;
    private Document document;
    private Host host;
    private Path file;
    private boolean applies;
    private BlockbenchView.Mode mode = BlockbenchView.Mode.TEXT;
    private Engine engine = Engine.STOPPED;
    private String engineFailure;
    private boolean pageLoaded;
    private boolean pageReady;
    /** The model file Blockbench shows (or is loading), or null. */
    private Path shown;
    /** The model last sent from the editor, as JSON; null before the first. */
    private JsonElement sent;
    /** The model as Blockbench last wrote it; null while a load is on its way. */
    private JsonElement page;
    /** Counts loads, so textures read for an earlier one are dropped. */
    private int loadGeneration;

    // Progress throttling, touched on the engine's thread.
    private BrowserRuntime.Stage lastStage;
    private int lastPercent = Integer.MIN_VALUE;

    @Autowired
    public BlockbenchPresenter(BrowserRuntime runtime, ModelTextures.Store textures, UiExecutor ui,
                               IntelliPProperties properties) {
        this(runtime, textures, ui, Debouncer.delayed(Duration.ofMillis(400), "blockbench-sync"),
                properties.blockbench().url(), properties.blockbench().enabled());
    }

    BlockbenchPresenter(BrowserRuntime runtime, ModelTextures.Store textures, UiExecutor ui, Debouncer push,
                        String url, boolean enabled) {
        this.runtime = runtime;
        this.textures = textures;
        this.ui = ui;
        this.push = push;
        this.url = url;
        this.enabled = enabled;
    }

    /** Binds the view, the document it mirrors and the IDE. Must be called on the UI thread. */
    public void attach(BlockbenchView view, Document document, Host host) {
        this.view = view;
        this.document = document;
        this.host = host;
        view.setListener(this);
        view.setModeSwitch(false, null);
        view.showMode(BlockbenchView.Mode.TEXT);
    }

    /** Whether Blockbench edits {@code path}; other editors (misode) then leave it alone. */
    public boolean claims(Path path) {
        return enabled && ModelTextures.isModel(path);
    }

    @Override
    public void documentOpened(Path opened, String text) {
        file = opened;
        refresh();
    }

    @Override
    public void textChanged(String text) {
        if (pageReady && applies && mode != BlockbenchView.Mode.TEXT) {
            push.submit(() -> ui.execute(() -> pushModel(false)));
        }
    }

    @Override
    public void onModeSelected(BlockbenchView.Mode selected) {
        mode = selected;
        view.showMode(selected);
        if (selected != BlockbenchView.Mode.TEXT && applies) {
            show();
        }
    }

    @Override
    public void onPageReady() {
        pageReady = true;
        view.hideProgress();
        shown = null;
        if (applies && mode != BlockbenchView.Mode.TEXT) {
            pushModel(true);
        }
    }

    @Override
    public void onPageFailed(String message) {
        pageLoaded = false;
        pageReady = false;
        shown = null;
        view.showMessage("Could not load Blockbench: " + message + ". Blockbench needs an internet connection.");
    }

    @Override
    public void onModelLoaded(String text) {
        page = JsonSync.parse(text).orElse(null);
    }

    @Override
    public void onModelFailed(String message) {
        log.info("Blockbench cannot open {}: {}", shown, message);
        view.setNotice("Blockbench cannot open this model: " + message);
    }

    @Override
    public void onModelChanged(String text) {
        if (!pageReady || shown == null || !shown.equals(file) || page == null) {
            return;
        }
        Optional<JsonElement> value = JsonSync.parse(text);
        if (value.isEmpty() || value.get().equals(page)) {
            return;
        }
        page = value.get();
        sent = value.get();
        view.setNotice(null);
        document.replaceText(text);
    }

    @Override
    public void onTextureChanged(String location, byte[] png) {
        Path model = shown;
        if (model == null) {
            return;
        }
        textures.save(model, location, png, host.resourcePacks()).whenComplete((written, error) -> ui.execute(() -> {
            if (error != null) {
                Throwable cause = error instanceof CompletionException && error.getCause() != null ? error.getCause() : error;
                log.warn("Cannot save texture {} of {}", location, model, cause);
                host.showStatus("Cannot save texture " + location + ": " + cause.getMessage(), false);
            } else {
                host.showStatus("Saved texture " + written.getFileName(), false);
            }
        }));
    }

    @Override
    public void onSaveRequested() {
        host.save();
    }

    /** Re-evaluates whether Blockbench edits the open file. */
    private void refresh() {
        applies = claims(file);
        if (!applies) {
            view.setModeSwitch(false, null);
            view.showMode(BlockbenchView.Mode.TEXT);
            return;
        }
        view.setModeSwitch(true, "Blockbench: " + file.getFileName());
        view.showMode(mode);
        if (mode != BlockbenchView.Mode.TEXT) {
            show();
        }
    }

    /** Gets the model on screen: starts the engine and loads Blockbench first if needed. */
    private void show() {
        switch (engine) {
            case STOPPED -> startEngine();
            case STARTING -> { }
            case FAILED -> view.showMessage(engineFailure);
            case READY -> {
                if (!pageLoaded) {
                    loadPage();
                } else if (pageReady) {
                    pushModel(false);
                }
            }
        }
    }

    private void loadPage() {
        pageLoaded = true;
        pageReady = false;
        shown = null;
        view.showProgress("Loading Blockbench…", -1);
        view.loadPage(url);
    }

    private void startEngine() {
        engine = Engine.STARTING;
        view.showProgress("Preparing Blockbench…", -1);
        runtime.start(this::progress).whenComplete((ignored, error) -> ui.execute(() -> {
            if (error != null) {
                Throwable cause = error instanceof CompletionException && error.getCause() != null ? error.getCause() : error;
                engine = Engine.FAILED;
                engineFailure = "The browser engine for Blockbench cannot run here: " + cause.getMessage();
                view.showMessage(engineFailure);
                host.showStatus(engineFailure, false);
                return;
            }
            engine = Engine.READY;
            host.showStatus("Browser engine ready", false);
            if (applies && mode != BlockbenchView.Mode.TEXT) {
                loadPage();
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
            host.showStatus(rounded >= 0 ? message + " " + rounded + "%" : message, true);
        });
    }

    /**
     * Opens the editor's model in Blockbench, with its textures, unless Blockbench already shows it ({@code force}
     * reloads anyway). A blank file is an empty model; invalid JSON keeps the last valid model on screen.
     */
    private void pushModel(boolean force) {
        if (!pageReady || !applies || mode == BlockbenchView.Mode.TEXT) {
            return;
        }
        String text = document.text();
        boolean blank = text.isBlank();
        Optional<JsonElement> value = blank ? Optional.of(new JsonObject()) : JsonSync.parse(text);
        if (value.isEmpty()) {
            view.setNotice("The JSON has errors: Blockbench shows the last valid version");
            return;
        }
        view.setNotice(null);
        boolean same = Objects.equals(shown, file);
        if (!force && same && (value.get().equals(sent) || value.get().equals(page))) {
            return;
        }
        Path model = file;
        String modelText = blank ? "{}" : text;
        String name = model.getFileName().toString();
        shown = model;
        sent = value.get();
        page = null;
        int generation = ++loadGeneration;
        textures.load(model, modelText, host.resourcePacks()).whenComplete((found, error) -> ui.execute(() -> {
            if (generation != loadGeneration) {
                return;
            }
            if (error != null) {
                log.warn("Cannot read the textures of {}", model, error);
            }
            view.loadModel(name, modelText, error != null || found == null ? Map.of() : found);
        }));
    }
}
