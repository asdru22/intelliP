package com.asdrucorp.intellip.ui.blockbench;

import com.asdrucorp.intellip.presenter.EditorMode;
import com.asdrucorp.intellip.presenter.BlockbenchView;
import com.asdrucorp.intellip.presenter.Theme;
import com.asdrucorp.intellip.ui.browser.BrowserPane;
import com.asdrucorp.intellip.ui.browser.ModeSwitch;
import com.asdrucorp.intellip.ui.editor.EditorModeIcons;
import com.google.gson.Gson;
import com.google.gson.JsonObject;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Component;

import javax.swing.JComponent;
import javax.swing.JPanel;
import java.awt.BorderLayout;
import java.util.Base64;
import java.util.Map;
import java.util.function.Consumer;

/**
 * Blockbench's web app in an embedded Chromium ({@link BrowserPane}), next to or instead of the editor. Passive: it
 * shows the setup card, the page or a message as the presenter says, opens models through a small script injected into
 * the page ({@code /blockbench/bridge.js}) and reports what the script sees: the model after a load or an edit, painted
 * textures, saves. Its Text / Split / Blockbench switch sits in the editor tab's header.
 */
@Component
@Lazy
public final class BlockbenchPanel extends JPanel implements BlockbenchView {

    private static final Logger log = LoggerFactory.getLogger(BlockbenchPanel.class);
    private static final String BRIDGE = BrowserPane.readScript("/blockbench/bridge.js");
    private static final Gson GSON = new Gson();

    private final BrowserPane pane = new BrowserPane("Blockbench", "Setting up Blockbench",
            "Model editor by blockbench.net");
    private final ModeSwitch<EditorMode> modeSwitch;

    private Listener listener = new Listener() {
        @Override
        public void onModeSelected(EditorMode mode) {
        }

        @Override
        public void onPageReady() {
        }

        @Override
        public void onPageFailed(String message) {
        }

        @Override
        public void onModelLoaded(String text) {
        }

        @Override
        public void onModelFailed(String message) {
        }

        @Override
        public void onModelChanged(String text) {
        }

        @Override
        public void onTextureChanged(String location, byte[] png) {
        }

        @Override
        public void onSaveRequested() {
        }
    };
    private Consumer<EditorMode> layoutHandler = mode -> { };

    public BlockbenchPanel() {
        super(new BorderLayout());
        add(pane, BorderLayout.CENTER);
        modeSwitch = new ModeSwitch<>(EditorMode.class, mode -> listener.onModeSelected(mode))
                .add(EditorMode.TEXT, EditorModeIcons.text(), "Text", "Editor only")
                .add(EditorMode.SPLIT, EditorModeIcons.split(), "Split", "Editor and Blockbench side by side, synced as you edit")
                .add(EditorMode.VIEW, EditorModeIcons.blockbench(), "Blockbench", "Blockbench only");
        pane.setBridge(() -> BRIDGE);
        pane.setMessageHandler(this::receive);
        pane.setFailureHandler(error -> listener.onPageFailed(error));
    }

    /** The Text / Split / Blockbench switch, for the window to place in the editor tab's header. */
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
        modeSwitch.setTooltip(EditorMode.VIEW, description == null ? "Blockbench only" : description);
    }

    @Override
    public void showMode(EditorMode mode) {
        modeSwitch.select(mode);
        layoutHandler.accept(mode);
    }

    @Override
    public void showProgress(String message, int percent) {
        pane.showProgress(message, percent);
    }

    @Override
    public void hideProgress() {
        pane.hideProgress();
    }

    @Override
    public void showMessage(String message) {
        pane.showMessage(message);
    }

    @Override
    public void setNotice(String notice) {
        pane.setNotice(notice);
    }

    @Override
    public void loadPage(String url) {
        pane.loadPage(url);
    }

    @Override
    public void loadModel(String name, String text, Map<String, String> textures) {
        JsonObject message = new JsonObject();
        message.addProperty("name", name);
        message.addProperty("text", text);
        JsonObject images = new JsonObject();
        textures.forEach(images::addProperty);
        message.add("textures", images);
        pane.execute("window.__intellip && window.__intellip.open(" + GSON.toJson(message) + ");");
    }

    @Override
    public void applyTheme(Theme theme) {
        pane.applyTheme();
    }

    private void receive(JsonObject message) {
        String type = string(message, "type");
        switch (type) {
            case "ready" -> listener.onPageReady();
            case "loaded" -> listener.onModelLoaded(string(message, "text"));
            case "changed" -> listener.onModelChanged(string(message, "text"));
            case "texture" -> {
                try {
                    listener.onTextureChanged(string(message, "location"),
                            Base64.getDecoder().decode(string(message, "png")));
                } catch (IllegalArgumentException e) {
                    log.debug("Ignoring a texture from Blockbench that is not base64", e);
                }
            }
            case "save" -> listener.onSaveRequested();
            case "error" -> listener.onModelFailed(string(message, "text"));
            default -> log.debug("Ignoring message from Blockbench: {}", type);
        }
    }

    private static String string(JsonObject message, String key) {
        return message.has(key) && !message.get(key).isJsonNull() ? message.get(key).getAsString() : "";
    }
}
