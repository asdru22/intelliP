package com.asdrucorp.intellip.ui.misode;

import com.asdrucorp.intellip.misode.PackMirror;
import com.asdrucorp.intellip.presenter.EditorMode;
import com.asdrucorp.intellip.presenter.MisodeView;
import com.asdrucorp.intellip.presenter.Theme;
import com.asdrucorp.intellip.ui.browser.BrowserPane;
import com.asdrucorp.intellip.ui.browser.ModeSwitch;
import com.asdrucorp.intellip.ui.editor.EditorModeIcons;
import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Component;

import javax.swing.JComponent;
import javax.swing.JPanel;
import java.awt.BorderLayout;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Consumer;

/**
 * misode in an embedded Chromium (JCEF, {@link BrowserPane}), next to or instead of the editor. Passive: it shows the
 * setup card, the page or a message as the presenter says, carries text both ways through a small script injected into
 * the page ({@code /misode/bridge.js}), and reports the mode picked in its switch, which sits in the editor tab's header.
 * The browser is created on the first {@link #loadPage}, after the presenter has started the engine.
 */
@Component
@Lazy
public final class MisodePanel extends JPanel implements MisodeView {

    private static final Logger log = LoggerFactory.getLogger(MisodePanel.class);
    private static final String BRIDGE = BrowserPane.readScript("/misode/bridge.js");
    private static final Gson GSON = new Gson();

    private final BrowserPane pane = new BrowserPane("misode", "Setting up misode", "Generators by misode.github.io");
    private final ModeSwitch<EditorMode> modeSwitch;

    private Listener listener = new Listener() {
        @Override
        public void onModeSelected(EditorMode mode) {
        }

        @Override
        public void onPageReady(String text) {
        }

        @Override
        public void onPageTextChanged(String text) {
        }

        @Override
        public void onPageLeft() {
        }

        @Override
        public void onPageFailed(String message) {
        }

        @Override
        public void onMirrorState(Map<String, String> stamps) {
        }
    };
    private Consumer<EditorMode> layoutHandler = mode -> { };
    /** Read on the browser's thread when the bridge is injected. */
    private volatile String theme = "dark";
    /** Read on the browser's thread when the bridge is injected. */
    private volatile String mirrorRoot;

    public MisodePanel() {
        super(new BorderLayout());
        add(pane, BorderLayout.CENTER);
        modeSwitch = new ModeSwitch<>(EditorMode.class, mode -> listener.onModeSelected(mode))
                .add(EditorMode.TEXT, EditorModeIcons.text(), "Text", "Editor only")
                .add(EditorMode.SPLIT, EditorModeIcons.split(), "Split", "Editor and misode side by side, synced as you type")
                .add(EditorMode.VIEW, EditorModeIcons.misode(), "misode", "misode only");
        pane.setBridge(() -> BRIDGE.replace("%THEME%", theme).replace("'%MIRROR_ROOT%'", GSON.toJson(mirrorRoot)));
        pane.setMessageHandler(this::receive);
        pane.setFailureHandler(error -> listener.onPageFailed(error));
    }

    /** The Text / Split / misode switch, for the window to place in the editor tab's header. */
    public JComponent modeSwitch() {
        return modeSwitch;
    }

    /** Receives the mode to lay out; the window owns the editor area. */
    public void setLayoutHandler(Consumer<EditorMode> handler) {
        this.layoutHandler = handler;
    }

    @Override
    public void setListener(Listener listener) {
        this.listener = listener;
    }

    @Override
    public void setModeSwitch(boolean visible, String description) {
        modeSwitch.setVisible(visible);
        modeSwitch.setToolTipText(description);
        modeSwitch.setTooltip(EditorMode.VIEW, description == null ? "misode only" : description);
    }

    @Override
    public void showMode(EditorMode mode) {
        modeSwitch.select(mode);
        layoutHandler.accept(mode);
    }

    @Override
    public void showProgress(String text, int percent) {
        pane.showProgress(text, percent);
    }

    @Override
    public void hideProgress() {
        pane.hideProgress();
    }

    @Override
    public void showMessage(String text) {
        pane.showMessage(text);
    }

    @Override
    public void setNotice(String text) {
        pane.setNotice(text);
    }

    @Override
    public void loadPage(String url) {
        pane.loadPage(url);
    }

    private void receive(JsonObject message) {
        String type = message.has("type") ? message.get("type").getAsString() : "";
        String text = message.has("text") && !message.get("text").isJsonNull() ? message.get("text").getAsString() : "";
        switch (type) {
            case "ready" -> listener.onPageReady(text);
            case "changed" -> listener.onPageTextChanged(text);
            case "left" -> listener.onPageLeft();
            case "mirror" -> listener.onMirrorState(stamps(text));
            default -> log.debug("Ignoring message from misode: {}", type);
        }
    }

    /** Decodes the page's {@code {path: stamp|null}} report. */
    private static Map<String, String> stamps(String text) {
        Map<String, String> stamps = new HashMap<>();
        try {
            for (Map.Entry<String, JsonElement> entry : JsonParser.parseString(text).getAsJsonObject().entrySet()) {
                JsonElement stamp = entry.getValue();
                stamps.put(entry.getKey(), stamp.isJsonPrimitive() ? stamp.getAsString() : null);
            }
        } catch (RuntimeException e) {
            log.debug("Ignoring malformed mirror state from misode", e);
        }
        return stamps;
    }

    @Override
    public void sendText(String text) {
        pane.execute("window.__intellip && window.__intellip.setText(" + GSON.toJson(text) + ");");
    }

    @Override
    public void setMirrorRoot(String rootUri) {
        mirrorRoot = rootUri;
    }

    @Override
    public void sendMirror(PackMirror.Batch batch, PackMirror.Project project, boolean last, boolean reload) {
        JsonObject message = new JsonObject();
        JsonArray writes = new JsonArray();
        for (PackMirror.Write write : batch.writes()) {
            JsonObject entry = new JsonObject();
            entry.addProperty("path", write.path());
            entry.addProperty("stamp", write.stamp());
            entry.addProperty("text", write.text());
            writes.add(entry);
        }
        JsonArray deletes = new JsonArray();
        batch.deletes().forEach(deletes::add);
        message.add("writes", writes);
        message.add("deletes", deletes);
        message.addProperty("last", last);
        message.addProperty("reload", reload);
        if (project != null) {
            JsonObject meta = new JsonObject();
            meta.addProperty("name", project.name());
            meta.addProperty("rootUri", project.rootUri());
            meta.addProperty("namespace", project.namespace());
            meta.addProperty("version", project.version());
            message.add("project", meta);
        }
        pane.execute("window.__intellip && window.__intellip.mirror(" + GSON.toJson(message) + ");");
    }

    @Override
    public void applyTheme(Theme newTheme) {
        theme = newTheme == Theme.INTELLIJ ? "light" : "dark";
        pane.applyTheme();
        pane.execute("window.__intellip && window.__intellip.setTheme('" + theme + "');");
    }
}
