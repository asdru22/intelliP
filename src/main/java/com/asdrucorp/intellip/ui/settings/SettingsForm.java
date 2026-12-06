package com.asdrucorp.intellip.ui.settings;

import com.formdev.flatlaf.FlatClientProperties;

import javax.swing.BorderFactory;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JSeparator;
import java.awt.Component;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;

/**
 * Lays out a settings page like JetBrains does: a title, bold group headers followed by a line, and labelled fields in
 * three columns (label, control, unit). Presentation only.
 */
final class SettingsForm {

    private final JPanel panel = new JPanel(new GridBagLayout());
    private int row;

    SettingsForm() {
        panel.setBorder(BorderFactory.createEmptyBorder(16, 24, 24, 24));
    }

    JLabel title(String text) {
        JLabel title = new JLabel(text);
        title.putClientProperty(FlatClientProperties.STYLE_CLASS, "h2");
        full(title, 0);
        return title;
    }

    /** A JetBrains-style group title: bold text followed by a line. */
    void section(String text) {
        JPanel header = new JPanel(new GridBagLayout());
        header.setOpaque(false);
        JLabel label = new JLabel(text);
        label.putClientProperty(FlatClientProperties.STYLE, "font: bold");
        GridBagConstraints c = new GridBagConstraints();
        header.add(label, c);
        c.gridx = 1;
        c.weightx = 1;
        c.fill = GridBagConstraints.HORIZONTAL;
        c.insets = new Insets(0, 8, 0, 0);
        header.add(new JSeparator(), c);
        GridBagConstraints h = next();
        h.fill = GridBagConstraints.HORIZONTAL;
        h.insets = new Insets(20, 0, 8, 0);
        panel.add(header, h);
    }

    void field(String text, Component control, Component unit) {
        JLabel label = new JLabel(text);
        label.setLabelFor(control);
        GridBagConstraints l = constraints(0);
        l.gridy = row;
        l.insets = new Insets(4, 20, 4, 12);
        panel.add(label, l);
        GridBagConstraints f = constraints(1);
        f.gridy = row;
        f.insets = new Insets(4, 0, 4, 0);
        panel.add(control, f);
        if (unit != null) {
            GridBagConstraints u = constraints(2);
            u.gridy = row;
            u.insets = new Insets(4, 8, 4, 0);
            panel.add(unit, u);
        }
        row++;
    }

    void field(String text, Component control, String unit) {
        field(text, control, unit == null ? null : hint(unit));
    }

    /** A component across all three columns, {@code top} pixels below the row before. */
    void full(Component component, int top) {
        GridBagConstraints c = next();
        c.insets = new Insets(top, 0, 0, 0);
        panel.add(component, c);
    }

    /** A component across all three columns, indented like the fields. */
    void indented(Component component, int top) {
        GridBagConstraints c = next();
        c.insets = new Insets(top, 20, 0, 0);
        panel.add(component, c);
    }

    /** Constraints for the next row, across all three columns. */
    GridBagConstraints next() {
        GridBagConstraints c = constraints(0);
        c.gridy = row++;
        c.gridwidth = 3;
        return c;
    }

    void add(Component component, GridBagConstraints constraints) {
        panel.add(component, constraints);
    }

    /** Ends the page: what follows takes the remaining height, so the rows stay at the top. */
    JPanel finish() {
        GridBagConstraints filler = next();
        filler.weighty = 1;
        JPanel space = new JPanel();
        space.setOpaque(false);
        panel.add(space, filler);
        return panel;
    }

    static JLabel hint(String text) {
        JLabel label = new JLabel(text);
        label.putClientProperty(FlatClientProperties.STYLE_CLASS, "small");
        label.putClientProperty(FlatClientProperties.STYLE, "foreground: $Label.disabledForeground");
        return label;
    }

    private static GridBagConstraints constraints(int x) {
        GridBagConstraints c = new GridBagConstraints();
        c.gridx = x;
        c.anchor = GridBagConstraints.LINE_START;
        return c;
    }
}
