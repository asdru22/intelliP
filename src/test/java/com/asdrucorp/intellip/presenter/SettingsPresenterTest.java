package com.asdrucorp.intellip.presenter;

import com.asdrucorp.intellip.language.FallbackGrammar;
import com.asdrucorp.intellip.settings.KeyAction;
import com.asdrucorp.intellip.settings.Keymap;
import com.asdrucorp.intellip.settings.SettingsStore;
import com.asdrucorp.intellip.settings.Shortcut;
import com.asdrucorp.intellip.settings.SidebarWidths;
import com.asdrucorp.intellip.settings.UserSettings;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class SettingsPresenterTest {

    static final class FakeView implements SettingsView {
        Listener listener;
        Values values;
        int min;
        int max;
        int opened;
        SettingsView.Page page;
        List<KeymapRow> keymap = List.of();

        @Override
        public void setListener(Listener listener) {
            this.listener = listener;
        }

        @Override
        public void showValues(Values values) {
            this.values = values;
        }

        @Override
        public void setTreeIndentRange(int min, int max) {
            this.min = min;
            this.max = max;
        }

        @Override
        public void showKeymap(List<KeymapRow> rows) {
            keymap = rows;
        }

        @Override
        public void open(Page page) {
            opened++;
            this.page = page;
        }

        KeymapRow row(KeyAction action) {
            return keymap.stream().filter(row -> row.action() == action).findFirst().orElseThrow();
        }
    }

    static final class FakeHost implements SettingsPresenter.Host {
        final List<String> calls = new ArrayList<>();

        @Override
        public void applyTheme(Theme theme) {
            calls.add("theme " + theme);
        }

        @Override
        public void setTreeIndent(int treeIndent) {
            calls.add("indent " + treeIndent);
        }

        @Override
        public void setWordWrap(boolean wordWrap) {
            calls.add("wrap " + wordWrap);
        }

        Keymap keymap;
        SidebarWidths sidebars;
        boolean misodeMirror;

        @Override
        public void setMisodeMirror(boolean misodeMirror) {
            this.misodeMirror = misodeMirror;
        }

        @Override
        public void applyKeymap(Keymap keymap) {
            this.keymap = keymap;
        }

        @Override
        public void setSidebars(SidebarWidths widths) {
            this.sidebars = widths;
        }
    }

    @TempDir
    Path dir;

    private final FakeView view = new FakeView();
    private final FakeHost host = new FakeHost();
    private final UserSettings defaults = new UserSettings("darcula", 18, false);

    private SettingsPresenter attached() {
        SettingsPresenter presenter = new SettingsPresenter(new SettingsStore(dir.resolve("settings.json")), defaults);
        presenter.attach(view, host);
        return presenter;
    }

    @Test
    void attachAppliesTheDefaultsWhenNothingIsStored() {
        attached();
        assertThat(host.calls).containsExactly("theme DARCULA", "indent 18", "wrap false");
        assertThat(view.values).isEqualTo(new SettingsView.Values(Theme.DARCULA, 18, false));
        assertThat(view.min).isEqualTo(UserSettings.MIN_TREE_INDENT);
        assertThat(view.max).isEqualTo(UserSettings.MAX_TREE_INDENT);
    }

    @Test
    void changesApplyAtOnceAndSurviveARestart() {
        attached();
        host.calls.clear();
        view.listener.onThemeChanged(Theme.INTELLIJ);
        view.listener.onTreeIndentChanged(30);
        view.listener.onWordWrapChanged(true);
        assertThat(host.calls).containsExactly("theme INTELLIJ", "indent 30", "wrap true");
        assertThat(view.values).isEqualTo(new SettingsView.Values(Theme.INTELLIJ, 30, true));

        SettingsPresenter restarted = new SettingsPresenter(new SettingsStore(dir.resolve("settings.json")), defaults);
        assertThat(restarted.theme()).isEqualTo(Theme.INTELLIJ);
        FakeView otherView = new FakeView();
        restarted.attach(otherView, new FakeHost());
        assertThat(otherView.values).isEqualTo(new SettingsView.Values(Theme.INTELLIJ, 30, true));
    }

    @Test
    void imageEditorSidebarWidthsSurviveARestart() {
        attached();
        assertThat(host.sidebars).isEqualTo(SidebarWidths.DEFAULT);
        SettingsPresenter presenter = new SettingsPresenter(new SettingsStore(dir.resolve("settings.json")), defaults);
        presenter.attach(new FakeView(), new FakeHost());
        presenter.sidebarsResized(new SidebarWidths(120, 9999));

        FakeHost restartedHost = new FakeHost();
        new SettingsPresenter(new SettingsStore(dir.resolve("settings.json")), defaults).attach(new FakeView(),
                restartedHost);
        assertThat(restartedHost.sidebars).isEqualTo(new SidebarWidths(120,
                SidebarWidths.MAX_SIDE));
    }

    @Test
    void misodeMirrorDefaultsOnAndTheChoiceSurvivesARestart() {
        attached();
        assertThat(host.misodeMirror).isTrue();
        view.listener.onMisodeMirrorChanged(false);
        assertThat(host.misodeMirror).isFalse();
        assertThat(view.values.misodeMirror()).isFalse();

        FakeHost restartedHost = new FakeHost();
        new SettingsPresenter(new SettingsStore(dir.resolve("settings.json")), defaults).attach(new FakeView(),
                restartedHost);
        assertThat(restartedHost.misodeMirror).isFalse();
    }

    @Test
    void unchangedValuesAreNotReapplied() {
        attached();
        host.calls.clear();
        view.listener.onThemeChanged(Theme.DARCULA);
        view.listener.onTreeIndentChanged(18);
        view.listener.onWordWrapChanged(false);
        assertThat(host.calls).isEmpty();
        assertThat(dir.resolve("settings.json")).doesNotExist();
    }

    @Test
    void indentOutsideTheRangeIsClamped() {
        attached();
        view.listener.onTreeIndentChanged(1000);
        assertThat(view.values.treeIndent()).isEqualTo(UserSettings.MAX_TREE_INDENT);
        view.listener.onTreeIndentChanged(-3);
        assertThat(view.values.treeIndent()).isEqualTo(UserSettings.MIN_TREE_INDENT);
    }

    @Test
    void resetRestoresTheDefaults() {
        attached();
        view.listener.onThemeChanged(Theme.INTELLIJ_DARK);
        view.listener.onWordWrapChanged(true);
        host.calls.clear();
        view.listener.onResetRequested();
        assertThat(host.calls).containsExactly("theme DARCULA", "wrap false");
        assertThat(view.values).isEqualTo(new SettingsView.Values(Theme.DARCULA, 18, false));
    }

    @Test
    void aBrokenSettingsFileFallsBackToTheDefaults() throws Exception {
        Files.writeString(dir.resolve("settings.json"), "{\"theme\": 3, \"treeIndent\": \"wide\", \"wordWrap\": true");
        attached();
        assertThat(view.values).isEqualTo(new SettingsView.Values(Theme.DARCULA, 18, false));
    }

    @Test
    void openShowsTheTab() {
        attached().open();
        assertThat(view.opened).isEqualTo(1);
        assertThat(view.page).isEqualTo(SettingsView.Page.GENERAL);
    }

    private static Shortcut shortcut(String text) {
        return Shortcut.parse(text).orElseThrow();
    }

    @Test
    void theKeymapStartsOnTheDefaults() {
        attached();
        assertThat(host.keymap).isEqualTo(Keymap.DEFAULT);
        assertThat(view.keymap).hasSize(KeyAction.values().length);
        assertThat(view.row(KeyAction.FIND_IN_FILES).shortcuts()).containsExactly("Ctrl+Shift+F");
        assertThat(view.row(KeyAction.REDO).shortcuts()).containsExactly("Ctrl+Y", "Ctrl+Shift+Z");
        assertThat(view.keymap).allSatisfy(row -> {
            assertThat(row.modified()).isFalse();
            assertThat(row.conflicts()).as(row.name()).isEmpty();
        });
    }

    @Test
    void addedShortcutsApplyAtOnceAndSurviveARestart() {
        attached();
        view.listener.onShortcutAdded(KeyAction.SAVE, shortcut("ctrl shift S"), false);
        assertThat(host.keymap.shortcuts(KeyAction.SAVE)).containsExactly(shortcut("ctrl S"), shortcut("ctrl shift S"));
        assertThat(view.row(KeyAction.SAVE).modified()).isTrue();
        view.listener.onShortcutsRemoved(KeyAction.EXIT);
        assertThat(view.row(KeyAction.EXIT).shortcuts()).isEmpty();

        SettingsPresenter restarted = new SettingsPresenter(new SettingsStore(dir.resolve("settings.json")), defaults);
        assertThat(restarted.keymap().shortcuts(KeyAction.SAVE)).containsExactly(shortcut("ctrl S"), shortcut("ctrl shift S"));
        assertThat(restarted.keymap().shortcuts(KeyAction.EXIT)).isEmpty();
        assertThat(restarted.keymap().isModified(KeyAction.FIND)).isFalse();
    }

    @Test
    void conflictsAreReportedAndCanBeTakenOffTheOtherAction() {
        attached();
        assertThat(view.listener.onShortcutProbed(KeyAction.SAVE, shortcut("ctrl shift F")))
                .containsExactly("Find in Files… (Main menu)");
        // Image editor and project tree keys are never read at the same time: no conflict.
        assertThat(view.listener.onShortcutProbed(KeyAction.COPY_PATH, shortcut("ctrl Z"))).isEmpty();

        view.listener.onShortcutAdded(KeyAction.SAVE, shortcut("ctrl shift F"), false);
        assertThat(view.row(KeyAction.SAVE).conflicts()).containsExactly("Find in Files… (Main menu)");
        assertThat(view.row(KeyAction.FIND_IN_FILES).conflicts()).containsExactly("Save (Main menu)");

        view.listener.onShortcutAdded(KeyAction.SAVE, shortcut("ctrl shift F"), true);
        assertThat(view.row(KeyAction.FIND_IN_FILES).shortcuts()).isEmpty();
        assertThat(view.row(KeyAction.SAVE).conflicts()).isEmpty();
    }

    @Test
    void resetPutsActionsBackOnTheirDefaults() {
        attached();
        view.listener.onShortcutsRemoved(KeyAction.FIND);
        view.listener.onShortcutsRemoved(KeyAction.REPLACE);
        view.listener.onShortcutReset(KeyAction.FIND);
        assertThat(view.row(KeyAction.FIND).shortcuts()).containsExactly("Ctrl+F");
        assertThat(view.row(KeyAction.REPLACE).shortcuts()).isEmpty();
        view.listener.onKeymapReset();
        assertThat(host.keymap).isEqualTo(Keymap.DEFAULT);
        // The first page's Restore Defaults leaves the keymap alone.
        view.listener.onShortcutsRemoved(KeyAction.FIND);
        view.listener.onResetRequested();
        assertThat(host.keymap.shortcuts(KeyAction.FIND)).isEmpty();
    }

    @Test
    void unknownActionsAndUnreadableKeysInTheFileAreSkipped() throws Exception {
        Files.writeString(dir.resolve("settings.json"), """
                {"keymap": {"NO_SUCH_ACTION": ["ctrl K"], "SAVE": ["ctrl shift S", "not a key!", 3], "EXIT": "ctrl Q"}}
                """);
        attached();
        assertThat(host.keymap.shortcuts(KeyAction.SAVE)).containsExactly(shortcut("ctrl shift S"));
        assertThat(host.keymap.isModified(KeyAction.EXIT)).isFalse();
    }

    @Test
    void wordWrapReachesEveryTabAndNewOnes() {
        EditorPresenterTest.FakeTabsView tabs = new EditorPresenterTest.FakeTabsView();
        EditorPresenter editors = EditorPresenterTest.textOnly(FallbackGrammar::languages);
        editors.attach(tabs);
        editors.setWordWrap(true);
        assertThat(tabs.tabs).allMatch(tab -> tab.wordWrap);
    }
}
