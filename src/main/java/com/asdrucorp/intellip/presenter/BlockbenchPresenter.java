package com.asdrucorp.intellip.presenter;

import com.asdrucorp.intellip.IntelliPProperties;
import com.asdrucorp.intellip.blockbench.ModelTextures;
import com.asdrucorp.intellip.misode.JsonSync;
import com.asdrucorp.intellip.project.Workspace;
import com.google.gson.JsonElement;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.nio.file.Path;
import java.time.Duration;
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
public class BlockbenchPresenter implements BlockbenchView.Listener, DocumentObserver {

    private static final Logger log = LoggerFactory.getLogger(BlockbenchPresenter.class);

    /** What the presenter needs from the rest of the IDE. */
    @FunctionalInterface
    public interface Host {
        /** Saves the open document. */
        void save();
    }

    private final BrowserEngine engine;
    private final ModelTextures.Store textures;
    /** The open project: its resource packs are searched for textures. */
    private final Workspace workspace;
    private final UiExecutor ui;
    /** Progress and problems for the status bar. */
    private final StatusSink status;
    private final Debouncer push;
    private final String url;
    private final boolean enabled;

    // Touched on the UI thread only.
    private BlockbenchView view;
    private ActiveDocument document;
    private Host host;
    private Path file;
    private boolean applies;
    private EditorMode mode = EditorMode.TEXT;
    private boolean pageLoaded;
    private boolean pageReady;
    /** The model file Blockbench shows (or is loading), or null. */
    private Path shown;
    /** The model last sent from the editor, as JSON; null before the first. */
    private JsonElement sent;
    /** The model as Blockbench last wrote it; null while a load is on its way. */
    private JsonElement page;
    /** Counts loads, so textures read for an earlier one are dropped. */
    private final Latest loads = new Latest();

    @Autowired
    public BlockbenchPresenter(BrowserRuntime runtime, ModelTextures.Store textures, Workspace workspace, UiExecutor ui,
                               StatusSink status, IntelliPProperties properties) {
        this(runtime, textures, workspace, ui, status, Debouncer.delayed(Duration.ofMillis(400), "blockbench-sync"),
                properties.blockbench().url(), properties.blockbench().enabled());
    }

    BlockbenchPresenter(BrowserRuntime runtime, ModelTextures.Store textures, Workspace workspace, UiExecutor ui,
                        StatusSink status, Debouncer push, String url, boolean enabled) {
        this.textures = textures;
        this.workspace = workspace;
        this.ui = ui;
        this.status = status;
        this.engine = new BrowserEngine(runtime, ui, status, "Blockbench");
        this.push = push;
        this.url = url;
        this.enabled = enabled;
    }

    /** Binds the view, the document it mirrors and the IDE. Must be called on the UI thread. */
    public void attach(BlockbenchView view, ActiveDocument document, Host host) {
        this.view = view;
        this.document = document;
        this.host = host;
        view.setListener(this);
        view.setModeSwitch(false, null);
        view.showMode(EditorMode.TEXT);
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
        if (pageReady && applies && mode != EditorMode.TEXT) {
            push.submit(() -> ui.execute(() -> pushModel(false)));
        }
    }

    @Override
    public void onModeSelected(EditorMode selected) {
        mode = selected;
        view.showMode(selected);
        if (selected != EditorMode.TEXT && applies) {
            show();
        }
    }

    @Override
    public void onPageReady() {
        pageReady = true;
        view.hideProgress();
        shown = null;
        if (applies && mode != EditorMode.TEXT) {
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
        textures.save(model, location, png, workspace.resourcePacks()).whenComplete((written, error) -> ui.execute(() -> {
            if (error != null) {
                Throwable cause = error instanceof CompletionException && error.getCause() != null ? error.getCause() : error;
                log.warn("Cannot save texture {} of {}", location, model, cause);
                status.show("Cannot save texture " + location + ": " + cause.getMessage(), false);
            } else {
                status.show("Saved texture " + written.getFileName(), false);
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
            view.showMode(EditorMode.TEXT);
            return;
        }
        view.setModeSwitch(true, "Blockbench: " + file.getFileName());
        view.showMode(mode);
        if (mode != EditorMode.TEXT) {
            show();
        }
    }

    /** Gets the model on screen: starts the engine and loads Blockbench first if needed. */
    private void show() {
        engine.whenReady(view, () -> {
            if (!applies || mode == EditorMode.TEXT) {
                return;
            }
            if (!pageLoaded) {
                loadPage();
            } else if (pageReady) {
                pushModel(false);
            }
        });
    }

    private void loadPage() {
        pageLoaded = true;
        pageReady = false;
        shown = null;
        view.showProgress("Loading Blockbench…", -1);
        view.loadPage(url);
    }

    /**
     * Opens the editor's model in Blockbench, with its textures, unless Blockbench already shows it ({@code force}
     * reloads anyway). A blank file is an empty model; invalid JSON keeps the last valid model on screen.
     */
    private void pushModel(boolean force) {
        if (!pageReady || !applies || mode == EditorMode.TEXT) {
            return;
        }
        Optional<PageJson> json = PageJson.fromEditor(document.text());
        if (json.isEmpty()) {
            view.setNotice(PageJson.invalidNotice("Blockbench"));
            return;
        }
        view.setNotice(null);
        JsonElement value = json.get().value();
        boolean same = Objects.equals(shown, file);
        if (!force && same && (value.equals(sent) || value.equals(page))) {
            return;
        }
        Path model = file;
        String modelText = json.get().text();
        String name = model.getFileName().toString();
        shown = model;
        sent = value;
        page = null;
        int generation = loads.next();
        textures.load(model, modelText, workspace.resourcePacks()).whenComplete((found, error) -> ui.execute(() -> {
            if (!loads.isCurrent(generation)) {
                return;
            }
            if (error != null) {
                log.warn("Cannot read the textures of {}", model, error);
            }
            view.loadModel(name, modelText, error != null || found == null ? Map.of() : found);
        }));
    }
}
