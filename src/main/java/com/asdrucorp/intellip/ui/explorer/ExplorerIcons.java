package com.asdrucorp.intellip.ui.explorer;

import javax.swing.Icon;
import javax.swing.UIManager;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Component;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.Arc2D;
import java.awt.geom.Path2D;

/** Small vector icons for the project tree's toolbar, in the JetBrains style. Colors follow the current theme. */
final class ExplorerIcons {

    private ExplorerIcons() {
    }

    /** Draws in a 16×16 box with the theme's icon color ({@code base}) and accent color ({@code accent}). */
    @FunctionalInterface
    private interface Painter {
        void paint(Graphics2D g, Color base, Color accent);
    }

    static Icon newFile() {
        return icon((g, base, accent) -> {
            Path2D page = new Path2D.Float();
            page.moveTo(8, 14.5);
            page.lineTo(3.5, 14.5);
            page.lineTo(3.5, 1.5);
            page.lineTo(8.5, 1.5);
            page.lineTo(11.5, 4.5);
            page.lineTo(11.5, 8);
            page.moveTo(8.5, 1.5);
            page.lineTo(8.5, 4.5);
            page.lineTo(11.5, 4.5);
            g.setColor(base);
            g.draw(page);
            plus(g, accent);
        });
    }

    static Icon newFolder() {
        return icon((g, base, accent) -> {
            Path2D folder = new Path2D.Float();
            folder.moveTo(8, 13.5);
            folder.lineTo(1.5, 13.5);
            folder.lineTo(1.5, 2.5);
            folder.lineTo(5.5, 2.5);
            folder.lineTo(7, 4.5);
            folder.lineTo(14.5, 4.5);
            folder.lineTo(14.5, 8);
            g.setColor(base);
            g.draw(folder);
            plus(g, accent);
        });
    }

    static Icon refresh() {
        return icon((g, base, accent) -> {
            g.setColor(base);
            g.draw(new Arc2D.Float(2.5f, 2.5f, 11, 11, 70, 290, Arc2D.OPEN));
            Path2D head = new Path2D.Float();
            head.moveTo(9.5, 0.8);
            head.lineTo(10.6, 3.2);
            head.lineTo(8.2, 4.5);
            g.draw(head);
        });
    }

    static Icon collapseAll() {
        return icon((g, base, accent) -> {
            g.setColor(base);
            Path2D arrows = new Path2D.Float();
            arrows.moveTo(4, 2.5);
            arrows.lineTo(8, 6.5);
            arrows.lineTo(12, 2.5);
            arrows.moveTo(4, 13.5);
            arrows.lineTo(8, 9.5);
            arrows.lineTo(12, 13.5);
            g.draw(arrows);
        });
    }

    /** Two side-by-side panes, the left one marked as the selected tab. */
    static Icon packTabs() {
        return icon((g, base, accent) -> {
            g.setColor(base);
            g.draw(new java.awt.geom.RoundRectangle2D.Float(1.5f, 2.5f, 13, 11, 2, 2));
            g.draw(new java.awt.geom.Line2D.Float(8, 2.5f, 8, 13.5f));
            g.setColor(color("Component.focusColor", accent));
            g.setStroke(new BasicStroke(1.6f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g.draw(new java.awt.geom.Line2D.Float(3, 5, 6.5f, 5));
        });
    }

    private static void plus(Graphics2D g, Color accent) {
        g.setColor(accent);
        g.setStroke(new BasicStroke(1.6f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.draw(new java.awt.geom.Line2D.Float(12, 9, 12, 15));
        g.draw(new java.awt.geom.Line2D.Float(9, 12, 15, 12));
    }

    private static Icon icon(Painter painter) {
        return new Icon() {
            @Override
            public void paintIcon(Component c, Graphics graphics, int x, int y) {
                Graphics2D g = (Graphics2D) graphics.create();
                try {
                    g.translate(x, y);
                    g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                    g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
                    g.setStroke(new BasicStroke(1.2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                    Color base = color("Actions.Grey", c == null ? Color.GRAY : c.getForeground());
                    if (c != null && !c.isEnabled()) {
                        base = color("Label.disabledForeground", base);
                    }
                    painter.paint(g, base, color("Actions.Green", base));
                } finally {
                    g.dispose();
                }
            }

            @Override
            public int getIconWidth() {
                return 16;
            }

            @Override
            public int getIconHeight() {
                return 16;
            }
        };
    }

    private static Color color(String key, Color fallback) {
        Color color = UIManager.getColor(key);
        return color == null ? fallback : color;
    }
}
