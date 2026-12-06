package com.asdrucorp.intellip.ui;

import com.asdrucorp.intellip.presenter.Theme;
import com.formdev.flatlaf.FlatDarculaLaf;
import com.formdev.flatlaf.FlatDarkLaf;
import com.formdev.flatlaf.FlatIntelliJLaf;
import com.formdev.flatlaf.FlatLaf;

import javax.swing.UIManager;

/** Installs the FlatLaf look and feel matching a {@link Theme}, with JetBrains-like defaults. */
public final class FlatLafThemes {

    private FlatLafThemes() {
    }

    public static void install(Theme theme) {
        UIManager.put("ScrollBar.showButtons", false);
        UIManager.put("ScrollBar.width", 12);
        UIManager.put("ScrollBar.thumbArc", 999);
        UIManager.put("ScrollBar.thumbInsets", new java.awt.Insets(2, 2, 2, 2));
        UIManager.put("TabbedPane.showTabSeparators", true);
        UIManager.put("TabbedPane.tabHeight", 34);
        UIManager.put("Component.arc", 6);
        UIManager.put("Button.arc", 6);
        UIManager.put("TitlePane.unifiedBackground", true);
        UIManager.put("TitlePane.menuBarEmbedded", true);
        switch (theme) {
            case INTELLIJ -> FlatIntelliJLaf.setup();
            case INTELLIJ_DARK -> FlatDarkLaf.setup();
            case DARCULA -> FlatDarculaLaf.setup();
        }
    }

    public static Theme current() {
        return switch (UIManager.getLookAndFeel()) {
            case FlatDarculaLaf _ -> Theme.DARCULA;
            case FlatDarkLaf _ -> Theme.INTELLIJ_DARK;
            case FlatLaf laf when !laf.isDark() -> Theme.INTELLIJ;
            default -> Theme.DARCULA;
        };
    }
}
