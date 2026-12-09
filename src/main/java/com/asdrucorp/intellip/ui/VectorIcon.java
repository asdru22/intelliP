package com.asdrucorp.intellip.ui;

import javax.swing.Icon;
import javax.swing.UIManager;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Component;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.util.function.Consumer;

/**
 * A small icon drawn with Java2D in the JetBrains style. The painter draws in the icon's own box (origin at its top left
 * corner), antialiased, with a 1.2 px round stroke and the theme's icon color ({@link #foreground(Component)}) already
 * set. Anything the painter changes on the graphics stays inside one paint.
 */
public final class VectorIcon implements Icon {

    /** The usual icon size of toolbars, trees and tabs. */
    public static final int SIZE = 16;

    /** Draws an icon for the component it is painted on ({@code null} outside one). */
    @FunctionalInterface
    public interface Painter {
        void paint(Graphics2D g, Component c);
    }

    private final int size;
    private final Painter painter;

    private VectorIcon(int size, Painter painter) {
        this.size = size;
        this.painter = painter;
    }

    /** A 16×16 icon. */
    public static Icon of(Consumer<Graphics2D> painter) {
        return new VectorIcon(SIZE, (g, c) -> painter.accept(g));
    }

    /** A 16×16 icon whose painter also looks at the component (to draw it differently when disabled, say). */
    public static Icon of(Painter painter) {
        return new VectorIcon(SIZE, painter);
    }

    /** A square icon of {@code size} pixels. */
    public static Icon of(int size, Consumer<Graphics2D> painter) {
        return new VectorIcon(size, (g, c) -> painter.accept(g));
    }

    /** The theme's icon color, or its disabled color when {@code c} is disabled. */
    public static Color foreground(Component c) {
        if (c != null && !c.isEnabled()) {
            Color disabled = UIManager.getColor("Label.disabledForeground");
            if (disabled != null) {
                return disabled;
            }
        }
        Color grey = UIManager.getColor("Actions.Grey");
        if (grey != null) {
            return grey;
        }
        if (c != null && c.getForeground() != null) {
            return c.getForeground();
        }
        Color label = UIManager.getColor("Label.foreground");
        return label != null ? label : Color.GRAY;
    }

    /** {@code color} while {@code c} is enabled (or outside a component), else the theme's disabled icon color. */
    public static Color whenEnabled(Component c, Color color) {
        return c == null || c.isEnabled() ? color : foreground(c);
    }

    @Override
    public void paintIcon(Component c, Graphics graphics, int x, int y) {
        Graphics2D g = (Graphics2D) graphics.create();
        try {
            g.translate(x, y);
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            g.setStroke(new BasicStroke(1.2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g.setColor(foreground(c));
            painter.paint(g, c);
        } finally {
            g.dispose();
        }
    }

    @Override
    public int getIconWidth() {
        return size;
    }

    @Override
    public int getIconHeight() {
        return size;
    }
}
