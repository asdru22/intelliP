package com.asdrucorp.intellip.presenter;

/** IDE color themes. The view decides how each one looks. */
public enum Theme {
    DARCULA("darcula", "Darcula"), INTELLIJ("intellij", "IntelliJ Light"), INTELLIJ_DARK("intellij-dark", "IntelliJ Dark"),
    ACCENT_GLASS("accent-glass", "Accent Glass");

    private final String id;
    private final String displayName;

    Theme(String id, String displayName) {
        this.id = id;
        this.displayName = displayName;
    }

    /** The id used in configuration and the settings file; {@link #fromConfig} reads it back. */
    public String id() {
        return id;
    }

    public String displayName() {
        return displayName;
    }

    public static Theme fromConfig(String value) {
        if ("intellij".equalsIgnoreCase(value) || "light".equalsIgnoreCase(value)) {
            return INTELLIJ;
        }
        if ("intellij-dark".equalsIgnoreCase(value) || "intellij_dark".equalsIgnoreCase(value)) {
            return INTELLIJ_DARK;
        }
        if ("accent-glass".equalsIgnoreCase(value) || "accent_glass".equalsIgnoreCase(value)) {
            return ACCENT_GLASS;
        }
        return DARCULA;
    }
}
