package com.asdrucorp.intellip.presenter;

import com.asdrucorp.intellip.IntelliPProperties;
import com.asdrucorp.intellip.language.DataPackLayout;
import com.asdrucorp.intellip.minecraft.MinecraftDataChangedEvent;
import com.asdrucorp.intellip.misode.JsonSync;
import com.asdrucorp.intellip.misode.MisodeGeneratorSource;
import com.asdrucorp.intellip.misode.MisodeGenerators;
import com.asdrucorp.intellip.misode.PackMirror;
import com.asdrucorp.intellip.project.ProjectOpenedEvent;
import com.google.gson.JsonElement;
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
public class MisodePresenter implements MisodeView.Listener, DocumentObserver {

    private static final Logger log = LoggerFactory.getLogger(MisodePresenter.class);

    private final MisodeGeneratorSource catalog;
    private final BrowserEngine engine;
    private final PackMirror.Planner mirror;
    private final UiExecutor ui;
    /** Progress and problems for the status bar. */
    private final StatusSink status;
    private final Debouncer push;
    private final String baseUrl;
    private final boolean enabled;
    /** Whether the project's packs are copied into misode; off leaves the page without a mirror root. */
    private boolean mirrorProject;

    // Touched on the UI thread only.
    private MisodeView view;
    private ActiveDocument document;
    private MisodeGenerators generators = MisodeGenerators.EMPTY;
    private String version;
    /** Where data packs of the active version keep each kind of resource. */
    private DataPackLayout layout = DataPackLayout.DEFAULT;
    private String filePath;
    private MisodeGenerators.Generator generator;
    private EditorMode mode = EditorMode.TEXT;
    private String loadedUrl;
    private boolean pageReady;
    /** The JSON value both sides show, as far as we know; null before the first sync. */
    private JsonElement synced;
    /** The project folder mirrored into misode, or null. */
    private Path projectFolder;
    /** Counts page loads, so a mirror planned for an earlier page is dropped. */
    private final Latest pages = new Latest();
    /** The stamps misode holds for the current page's mirror root; null before the page reported them. */
    private Map<String, String> mirrored;
    /** Files another editor (Blockbench) owns: misode offers no generator for them. */
    private Predicate<Path> claimed = file -> false;

    @Autowired
    public MisodePresenter(MisodeGeneratorSource catalog, BrowserRuntime runtime, PackMirror.Planner mirror,
                           UiExecutor ui, StatusSink status, IntelliPProperties properties) {
        this(catalog, runtime, mirror, ui, status, Debouncer.delayed(Duration.ofMillis(300), "misode-sync"),
                properties.misode().url(), properties.misode().enabled(), properties.misode().mirrorProject());
    }

    MisodePresenter(MisodeGeneratorSource catalog, BrowserRuntime runtime, PackMirror.Planner mirror, UiExecutor ui,
                    StatusSink status, Debouncer push, String baseUrl, boolean enabled) {
        this(catalog, runtime, mirror, ui, status, push, baseUrl, enabled, true);
    }

    MisodePresenter(MisodeGeneratorSource catalog, BrowserRuntime runtime, PackMirror.Planner mirror, UiExecutor ui,
                    StatusSink status, Debouncer push, String baseUrl, boolean enabled, boolean mirrorProject) {
        this.mirrorProject = mirrorProject;
        this.catalog = catalog;
        this.mirror = mirror;
        this.ui = ui;
        this.status = status;
        this.engine = new BrowserEngine(runtime, ui, status, "misode");
        this.push = push;
        this.baseUrl = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
        this.enabled = enabled;
    }

    /** Binds the view and the document it mirrors. Must be called on the UI thread. */
    public void attach(MisodeView view, ActiveDocument document) {
        this.view = view;
        this.document = document;
        view.setListener(this);
        view.setModeSwitch(false, null);
        view.showMode(EditorMode.TEXT);
        if (enabled) {
            catalog.generators().thenAccept(loaded -> ui.execute(() -> {
                generators = loaded;
                refresh();
            }));
        }
    }

    /**
     * Whether the project's packs are copied into misode; the next page load applies it (the one on screen reloads).
     * Must be called on the UI thread.
     */
    public void setMirrorProject(boolean mirrorProject) {
        if (mirrorProject == this.mirrorProject) {
            return;
        }
        this.mirrorProject = mirrorProject;
        loadedUrl = null;
        if (view != null && generator != null && mode != EditorMode.TEXT && engine.ready()) {
            load();
        }
    }

    /** Files misode leaves to another editor, such as models, which Blockbench edits. Set before {@link #attach}. */
    public void setClaimedFiles(Predicate<Path> claimed) {
        this.claimed = claimed;
    }

    @EventListener
    public void onProjectOpened(ProjectOpenedEvent event) {
        setProject(event.root());
    }

    /** The project folder whose packs misode should know; null for none. Must be called on the UI thread. */
    public void setProject(Path folder) {
        if (Objects.equals(folder, projectFolder)) {
            return;
        }
        projectFolder = folder;
        // The next page mirrors the new project; reload the one on screen.
        loadedUrl = null;
        if (view != null && generator != null && mode != EditorMode.TEXT && engine.ready()) {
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
        if (pageReady && mode != EditorMode.TEXT) {
            push.submit(() -> ui.execute(this::pushText));
        }
    }

    @EventListener
    public void onMinecraftDataChanged(MinecraftDataChangedEvent event) {
        ui.execute(() -> {
            version = event.version();
            layout = event.languages().game().dataPackLayout();
            if (view != null) {
                refresh();
            }
        });
    }

    @Override
    public void onModeSelected(EditorMode selected) {
        mode = selected;
        view.showMode(selected);
        if (selected != EditorMode.TEXT && generator != null) {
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
        pages.invalidate();
        view.setNotice("Not synced: misode shows another page. Switch to Text and back to return.");
    }

    @Override
    public void onMirrorState(Map<String, String> stamps) {
        int generation = pages.current();
        Path folder = mirrorFolder();
        if (folder == null) {
            mirrored = null;
            view.sendMirror(new PackMirror.Batch(List.of(), List.of()), null, true, false);
            return;
        }
        mirror.plan(folder, stamps, generators.knownVersion(version).orElse(null))
                .whenComplete((plan, error) -> ui.execute(() -> {
                    if (!pages.isCurrent(generation)) {
                        return;
                    }
                    if (error != null) {
                        log.warn("Cannot mirror {} into misode", folder, error);
                        status.show("misode does not know the project's files: " + error.getMessage(), false);
                        view.sendMirror(new PackMirror.Batch(List.of(), List.of()), null, true, false);
                        return;
                    }
                    apply(plan, true);
                }));
    }

    /** Mirrors what changed since the page was loaded, reloading it only for added or removed files. */
    private void resync() {
        int generation = pages.current();
        Path folder = mirrorFolder();
        Map<String, String> current = mirrored;
        if (folder == null || current == null) {
            return;
        }
        mirror.plan(folder, current, generators.knownVersion(version).orElse(null))
                .whenComplete((plan, error) -> ui.execute(() -> {
                    if (error != null) {
                        log.warn("Cannot mirror {} into misode", folder, error);
                    } else if (pages.isCurrent(generation) && pageReady && !plan.isEmpty()) {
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
            pages.invalidate();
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
        pages.invalidate();
        view.showMessage("Could not load misode: " + message + ". misode needs an internet connection.");
    }

    /** Re-evaluates which generator, if any, edits the open file. */
    private void refresh() {
        generator = filePath != null && claimed.test(Path.of(filePath))
                ? null : generators.find(filePath, version, layout).orElse(null);
        if (generator == null) {
            view.setModeSwitch(false, null);
            view.showMode(EditorMode.TEXT);
            return;
        }
        view.setModeSwitch(true, "misode " + generator.id() + " generator");
        view.showMode(mode);
        if (mode != EditorMode.TEXT) {
            show();
        }
    }

    /** Gets the generator page on screen: starts the engine first if needed. */
    private void show() {
        engine.whenReady(view, () -> {
            if (generator != null && mode != EditorMode.TEXT) {
                load();
            }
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
        pages.invalidate();
        view.showProgress("Loading misode…", -1);
        Path folder = mirrorFolder();
        view.setMirrorRoot(folder == null ? null : PackMirror.rootUri(folder));
        view.loadPage(url);
    }

    /** The folder whose packs are copied into misode, or null when there is none or mirroring is off. */
    private Path mirrorFolder() {
        return mirrorProject ? projectFolder : null;
    }

    /** The page of {@code gen}, at the active Minecraft version when misode knows it. */
    String url(MisodeGenerators.Generator gen) {
        return baseUrl + "/" + gen.url() + "/"
                + generators.knownVersion(version).map(known -> "?version=" + known).orElse("");
    }

    /** Sends the editor's text to the page unless it is invalid or already there. A blank file is an empty object. */
    private void pushText() {
        if (!pageReady || generator == null || mode == EditorMode.TEXT) {
            return;
        }
        Optional<PageJson> json = PageJson.fromEditor(document.text());
        if (json.isEmpty()) {
            view.setNotice(PageJson.invalidNotice("misode"));
            return;
        }
        view.setNotice(null);
        if (json.get().value().equals(synced)) {
            return;
        }
        synced = json.get().value();
        view.sendText(json.get().text());
    }
}
