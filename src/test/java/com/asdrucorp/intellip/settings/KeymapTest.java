package com.asdrucorp.intellip.settings;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class KeymapTest {

    private static Shortcut shortcut(String text) {
        return Shortcut.parse(text).orElseThrow();
    }

    @Test
    void shortcutsReadBothFormsAndPrintTheStoredOne() {
        assertThat(shortcut("ctrl shift F")).isEqualTo(new Shortcut(true, false, true, false, "F"));
        assertThat(shortcut("Ctrl+Shift+F")).isEqualTo(shortcut("ctrl shift pressed F"));
        assertThat(shortcut("alt RIGHT").toString()).isEqualTo("alt RIGHT");
        assertThat(Shortcut.parse("ctrl")).isEmpty();
        assertThat(Shortcut.parse("ctrl A B")).isEmpty();
        assertThat(Shortcut.parse("ctrl !")).isEmpty();
    }

    @Test
    void shortcutsDisplayLikeJetBrains() {
        assertThat(shortcut("ctrl alt shift S").display()).isEqualTo("Ctrl+Alt+Shift+S");
        assertThat(shortcut("alt RIGHT").display()).isEqualTo("Alt+Right");
        assertThat(shortcut("ctrl SLASH").display()).isEqualTo("Ctrl+/");
        assertThat(shortcut("PAGE_UP").display()).isEqualTo("Page Up");
        assertThat(shortcut("BACK_SPACE").display()).isEqualTo("Backspace");
    }

    @Test
    void onlyChangesAreKept() {
        Keymap changed = Keymap.DEFAULT.with(KeyAction.SAVE, List.of(shortcut("ctrl shift S")));
        assertThat(changed.overrides()).containsOnlyKeys(KeyAction.SAVE);
        assertThat(changed.with(KeyAction.SAVE, KeyAction.SAVE.defaults())).isEqualTo(Keymap.DEFAULT);
        assertThat(changed.reset(KeyAction.SAVE)).isEqualTo(Keymap.DEFAULT);
        assertThat(changed.adding(KeyAction.SAVE, shortcut("ctrl shift S"))).isEqualTo(changed);
    }

    @Test
    void conflictsOnlyWhereBothKeysAreRead() {
        // Main menu keys work everywhere.
        assertThat(Keymap.DEFAULT.conflicts(KeyAction.FIND, shortcut("ctrl S"))).containsExactly(KeyAction.SAVE);
        // The project tree and the image editor never read keys at the same time.
        assertThat(Keymap.DEFAULT.conflicts(KeyAction.TREE_DELETE, shortcut("BACK_SPACE"))).isEmpty();
        assertThat(Keymap.DEFAULT.conflicts(KeyAction.UNDO, shortcut("ctrl Z"))).isEmpty();
        for (KeyAction action : KeyAction.values()) {
            assertThat(Keymap.DEFAULT.conflicts(action)).as(action.name()).isEmpty();
        }
    }
}
