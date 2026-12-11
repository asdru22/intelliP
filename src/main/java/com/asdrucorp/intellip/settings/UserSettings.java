package com.asdrucorp.intellip.settings;

/**
 * The IDE settings the user changes from the Settings tab, as stored in {@code ~/.intellip/settings.json}.
 *
 * @param theme      the theme id: {@code darcula}, {@code intellij-dark} or {@code intellij}
 * @param treeIndent how far each level of the project tree is indented, in (unscaled) pixels
 * @param wordWrap   wrap long lines in the editor instead of scrolling sideways
 * @param keymap     the keyboard shortcuts
 * @param sidebars   the widths of the image editor's side columns
 * @param misodeMirror copy the open folder's packs into misode's own project, so its checker knows them
 */
public record UserSettings(String theme, int treeIndent, boolean wordWrap, Keymap keymap, SidebarWidths sidebars,
                           boolean misodeMirror) {

    public static final int MIN_TREE_INDENT = 4;
    public static final int MAX_TREE_INDENT = 48;

    public UserSettings {
        theme = theme == null || theme.isBlank() ? "darcula" : theme;
        treeIndent = Math.clamp(treeIndent, MIN_TREE_INDENT, MAX_TREE_INDENT);
        keymap = keymap == null ? Keymap.DEFAULT : keymap;
        sidebars = sidebars == null ? SidebarWidths.DEFAULT : sidebars;
    }

    public UserSettings(String theme, int treeIndent, boolean wordWrap, Keymap keymap, SidebarWidths sidebars) {
        this(theme, treeIndent, wordWrap, keymap, sidebars, true);
    }

    public UserSettings(String theme, int treeIndent, boolean wordWrap, Keymap keymap) {
        this(theme, treeIndent, wordWrap, keymap, SidebarWidths.DEFAULT);
    }

    /** Settings with the default keymap. */
    public UserSettings(String theme, int treeIndent, boolean wordWrap) {
        this(theme, treeIndent, wordWrap, Keymap.DEFAULT);
    }

    public UserSettings withTheme(String theme) {
        return new UserSettings(theme, treeIndent, wordWrap, keymap, sidebars, misodeMirror);
    }

    public UserSettings withTreeIndent(int treeIndent) {
        return new UserSettings(theme, treeIndent, wordWrap, keymap, sidebars, misodeMirror);
    }

    public UserSettings withWordWrap(boolean wordWrap) {
        return new UserSettings(theme, treeIndent, wordWrap, keymap, sidebars, misodeMirror);
    }

    public UserSettings withSidebars(SidebarWidths sidebars) {
        return new UserSettings(theme, treeIndent, wordWrap, keymap, sidebars, misodeMirror);
    }

    public UserSettings withKeymap(Keymap keymap) {
        return new UserSettings(theme, treeIndent, wordWrap, keymap, sidebars, misodeMirror);
    }

    public UserSettings withMisodeMirror(boolean misodeMirror) {
        return new UserSettings(theme, treeIndent, wordWrap, keymap, sidebars, misodeMirror);
    }
}
