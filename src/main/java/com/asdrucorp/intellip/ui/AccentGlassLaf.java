package com.asdrucorp.intellip.ui;

import com.formdev.flatlaf.FlatDarkLaf;

/**
 * The Accent Glass look and feel: near-black, flat, rounded, with teal accent tints. FlatLaf reads its colors and
 * shapes from {@code AccentGlassLaf.properties} next to this class, on top of {@link FlatDarkLaf}'s.
 */
public class AccentGlassLaf extends FlatDarkLaf {

    public static final String NAME = "Accent Glass";

    public static boolean setup() {
        return setup(new AccentGlassLaf());
    }

    @Override
    public String getName() {
        return NAME;
    }
}
