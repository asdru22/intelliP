package com.asdrucorp.intellip.ui.editor;

import javax.swing.Icon;
import javax.swing.UIManager;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Component;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.Line2D;
import java.awt.geom.Path2D;
import java.awt.geom.Rectangle2D;
import java.awt.geom.RoundRectangle2D;

/**
 * Vector icons for the switches in the editor tab's header (Text / Split / misode, Raw / Table), in the JetBrains style.
 * Colors follow the current theme.
 */
public final class EditorModeIcons {

    private EditorModeIcons() {
    }

    /** Editor only: a page with text lines. */
    public static Icon text() {
        return icon(g -> {
            g.draw(new RoundRectangle2D.Float(3.5f, 2.5f, 9, 11, 1.5f, 1.5f));
            g.draw(new Line2D.Float(5.5f, 6, 10.5f, 6));
            g.draw(new Line2D.Float(5.5f, 8.5f, 10.5f, 8.5f));
            g.draw(new Line2D.Float(5.5f, 11, 9, 11));
        });
    }

    /** Editor and misode side by side: two panes divided by a line. */
    public static Icon split() {
        return icon(g -> {
            g.draw(new RoundRectangle2D.Float(2, 2.5f, 12, 11, 1.5f, 1.5f));
            g.draw(new Line2D.Float(8, 3, 8, 13));
        });
    }

    /** misode only: a browser window with a title bar. */
    public static Icon misode() {
        return icon(g -> {
            g.draw(new RoundRectangle2D.Float(2, 2.5f, 12, 11, 1.5f, 1.5f));
            g.draw(new Line2D.Float(2, 5.5f, 14, 5.5f));
            g.draw(new Rectangle2D.Float(4, 7.5f, 3, 3));
            g.draw(new Line2D.Float(9, 8.5f, 12, 8.5f));
            g.draw(new Line2D.Float(9, 10.5f, 11, 10.5f));
        });
    }

    /** Blockbench only: a cube in isometric view. */
    public static Icon blockbench() {
        return icon(g -> {
            Path2D.Float outline = new Path2D.Float();
            outline.moveTo(8, 2);
            outline.lineTo(13.5f, 5);
            outline.lineTo(13.5f, 11);
            outline.lineTo(8, 14);
            outline.lineTo(2.5f, 11);
            outline.lineTo(2.5f, 5);
            outline.closePath();
            g.draw(outline);
            g.draw(new Line2D.Float(2.5f, 5, 8, 8));
            g.draw(new Line2D.Float(13.5f, 5, 8, 8));
            g.draw(new Line2D.Float(8, 8, 8, 14));
        });
    }

    /** A table: a frame with a header row and a key column. */
    public static Icon table() {
        return icon(g -> {
            g.draw(new RoundRectangle2D.Float(2, 2.5f, 12, 11, 1.5f, 1.5f));
            g.draw(new Line2D.Float(2, 6, 14, 6));
            g.draw(new Line2D.Float(2, 9.5f, 14, 9.5f));
            g.draw(new Line2D.Float(6, 2.5f, 6, 13.5f));
        });
    }

    /** A structured list: rows with bullets. */
    public static Icon structured() {
        return icon(g -> {
            for (float y : new float[]{4, 8, 12}) {
                g.fill(new Rectangle2D.Float(2.5f, y - 1, 2, 2));
                g.draw(new Line2D.Float(6.5f, y, 13.5f, y));
            }
        });
    }

    @FunctionalInterface
    private interface Painter {
        void paint(Graphics2D g);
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
                    g.setColor(color(c));
                    painter.paint(g);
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

    private static Color color(Component c) {
        Color color = UIManager.getColor("Actions.Grey");
        if (c != null && !c.isEnabled()) {
            color = UIManager.getColor("Label.disabledForeground");
        }
        if (color != null) {
            return color;
        }
        return c == null ? Color.GRAY : c.getForeground();
    }
}
