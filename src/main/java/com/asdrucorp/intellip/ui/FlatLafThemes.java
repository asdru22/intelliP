package com.asdrucorp.intellip.ui;

import com.asdrucorp.intellip.presenter.Theme;
import com.formdev.flatlaf.FlatDarculaLaf;
import com.formdev.flatlaf.FlatDarkLaf;
import com.formdev.flatlaf.FlatIntelliJLaf;
import com.formdev.flatlaf.FlatLaf;

import javax.swing.UIManager;
import java.awt.Insets;

/** Installs the FlatLaf look and feel matching a {@link Theme}, with JetBrains-like defaults. */
public final class FlatLafThemes {

    private FlatLafThemes() {
    }

    public static void install(Theme theme) {
        UIManager.put("ScrollBar.showButtons", false);
        UIManager.put("ScrollBar.width", 12);
        UIManager.put("ScrollBar.thumbArc", 999);
        UIManager.put("ScrollBar.thumbInsets", new Insets(2, 2, 2, 2));
        UIManager.put("TabbedPane.tabHeight", 34);
        // Values put here override every theme's properties: Accent Glass brings its own (null removes them).
        boolean ownShapes = theme == Theme.ACCENT_GLASS;
        UIManager.put("TabbedPane.showTabSeparators", ownShapes ? null : true);
        UIManager.put("Component.arc", ownShapes ? null : 6);
        UIManager.put("Button.arc", ownShapes ? null : 6);
        UIManager.put("TitlePane.unifiedBackground", true);
        UIManager.put("TitlePane.menuBarEmbedded", true);
        switch (theme) {
            case INTELLIJ -> FlatIntelliJLaf.setup();
            case INTELLIJ_DARK -> FlatDarkLaf.setup();
            case DARCULA -> FlatDarculaLaf.setup();
            case ACCENT_GLASS -> AccentGlassLaf.setup();
        }
    }

    public static Theme current() {
        return switch (UIManager.getLookAndFeel()) {
            case FlatDarculaLaf _ -> Theme.DARCULA;
            case AccentGlassLaf _ -> Theme.ACCENT_GLASS;
            case FlatDarkLaf _ -> Theme.INTELLIJ_DARK;
            case FlatLaf laf when !laf.isDark() -> Theme.INTELLIJ;
            default -> Theme.DARCULA;
        };
    }
}
