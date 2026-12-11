package com.asdrucorp.intellip.presenter;

import com.asdrucorp.intellip.IntelliPProperties;
import com.asdrucorp.intellip.settings.KeyAction;
import com.asdrucorp.intellip.settings.Keymap;
import com.asdrucorp.intellip.settings.SettingsStore;
import com.asdrucorp.intellip.settings.Shortcut;
import com.asdrucorp.intellip.settings.SidebarWidths;
import com.asdrucorp.intellip.settings.UserSettings;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * Drives the Settings tab: the theme, the project tree's indent, word wrap and the keymap. Values come from the
 * settings file, else from the {@code intellip.ui.*} configuration (the keymap from {@link KeyAction}'s defaults);
 * every change is applied through the {@link Host} at once and saved. The tab's Project page has a presenter of its
 * own ({@link ProjectSettingsPresenter}).
 */
@Component
public class SettingsPresenter implements SettingsView.Listener {

    /** Where settings take effect. Called on the UI thread. */
    public interface Host {
        void applyTheme(Theme theme);

        void setTreeIndent(int treeIndent);

        void setWordWrap(boolean wordWrap);

        void applyKeymap(Keymap keymap);

        /** Whether misode gets a copy of the project's packs. */
        default void setMisodeMirror(boolean misodeMirror) {
        }

        /** Sizes the image editor's side columns. */
        default void setSidebars(SidebarWidths widths) {
        }
    }

    private final SettingsStore store;
    private final UserSettings defaults;
    private UserSettings settings;
    private SettingsView view;
    private Host host;

    @Autowired
    public SettingsPresenter(SettingsStore store, IntelliPProperties properties) {
        this(store, new UserSettings(Theme.fromConfig(properties.ui().theme()).id(), properties.ui().treeIndent(),
                properties.ui().wordWrap(), Keymap.DEFAULT, SidebarWidths.DEFAULT, properties.misode().mirrorProject()));
    }

    SettingsPresenter(SettingsStore store, UserSettings defaults) {
        this.store = store;
        this.defaults = defaults;
        this.settings = store.load(defaults);
    }

    /** The theme to install before any window exists. */
    public Theme theme() {
        return Theme.fromConfig(settings.theme());
    }

    /** The keymap in use. */
    public Keymap keymap() {
        return settings.keymap();
    }

    /** Binds the view and applies every setting through {@code host}. Must be called on the UI thread. */
    public void attach(SettingsView view, Host host) {
        this.view = view;
        this.host = host;
        view.setListener(this);
        view.setTreeIndentRange(UserSettings.MIN_TREE_INDENT, UserSettings.MAX_TREE_INDENT);
        view.showValues(values());
        view.showKeymap(keymapRows());
        host.applyTheme(theme());
        host.setTreeIndent(settings.treeIndent());
        host.setWordWrap(settings.wordWrap());
        host.applyKeymap(settings.keymap());
        host.setMisodeMirror(settings.misodeMirror());
        host.setSidebars(settings.sidebars());
    }

    @EventListener
    public void onSidebarsResized(EditorEvent.SidebarsResized event) {
        sidebarsResized(event.widths());
    }

    /** The user dragged the image editor's side columns: their widths are kept for the next start. */
    public void sidebarsResized(SidebarWidths widths) {
        if (!widths.equals(settings.sidebars())) {
            update(settings.withSidebars(widths));
        }
    }

    /** Opens the Settings tab on its first page. */
    public void open() {
        open(SettingsView.Page.GENERAL);
    }

    public void open(SettingsView.Page page) {
        view.open(page);
    }

    @Override
    public void onThemeChanged(Theme theme) {
        if (theme != theme()) {
            update(settings.withTheme(theme.id()));
            host.applyTheme(theme);
        }
        view.showValues(values());
    }

    @Override
    public void onTreeIndentChanged(int treeIndent) {
        UserSettings changed = settings.withTreeIndent(treeIndent);
        if (changed.treeIndent() != settings.treeIndent()) {
            update(changed);
            host.setTreeIndent(changed.treeIndent());
        }
        view.showValues(values());
    }

    @Override
    public void onWordWrapChanged(boolean wordWrap) {
        if (wordWrap != settings.wordWrap()) {
            update(settings.withWordWrap(wordWrap));
            host.setWordWrap(wordWrap);
        }
        view.showValues(values());
    }

    @Override
    public void onMisodeMirrorChanged(boolean misodeMirror) {
        if (misodeMirror != settings.misodeMirror()) {
            update(settings.withMisodeMirror(misodeMirror));
            host.setMisodeMirror(misodeMirror);
        }
        view.showValues(values());
    }

    @Override
    public void onResetRequested() {
        onThemeChanged(Theme.fromConfig(defaults.theme()));
        onTreeIndentChanged(defaults.treeIndent());
        onWordWrapChanged(defaults.wordWrap());
        onMisodeMirrorChanged(defaults.misodeMirror());
    }

    @Override
    public List<String> onShortcutProbed(KeyAction action, Shortcut shortcut) {
        return settings.keymap().conflicts(action, shortcut).stream().map(SettingsPresenter::describe).toList();
    }

    @Override
    public void onShortcutAdded(KeyAction action, Shortcut shortcut, boolean removeConflicts) {
        Keymap keymap = settings.keymap().adding(action, shortcut);
        changeKeymap(removeConflicts ? keymap.removingConflicts(action, shortcut) : keymap);
    }

    @Override
    public void onShortcutsRemoved(KeyAction action) {
        changeKeymap(settings.keymap().with(action, List.of()));
    }

    @Override
    public void onShortcutReset(KeyAction action) {
        changeKeymap(settings.keymap().reset(action));
    }

    @Override
    public void onKeymapReset() {
        changeKeymap(Keymap.DEFAULT);
    }

    private void changeKeymap(Keymap keymap) {
        if (!keymap.equals(settings.keymap())) {
            update(settings.withKeymap(keymap));
            host.applyKeymap(keymap);
        }
        view.showKeymap(keymapRows());
    }

    private List<SettingsView.KeymapRow> keymapRows() {
        Keymap keymap = settings.keymap();
        List<SettingsView.KeymapRow> rows = new ArrayList<>();
        for (KeyAction action : KeyAction.values()) {
            rows.add(new SettingsView.KeymapRow(action, action.scope().label(), action.label(),
                    keymap.shortcuts(action).stream().map(Shortcut::display).toList(), keymap.isModified(action),
                    keymap.conflicts(action).stream().map(SettingsPresenter::describe).toList()));
        }
        return rows;
    }

    /** "Find (Editor)". */
    private static String describe(KeyAction action) {
        return action.label() + " (" + action.scope().label() + ")";
    }

    private void update(UserSettings changed) {
        settings = changed;
        store.save(changed);
    }

    private SettingsView.Values values() {
        return new SettingsView.Values(theme(), settings.treeIndent(), settings.wordWrap(),
                settings.misodeMirror());
    }
}
