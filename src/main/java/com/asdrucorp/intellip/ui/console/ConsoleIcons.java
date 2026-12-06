package com.asdrucorp.intellip.ui.console;

import javax.swing.Icon;
import javax.swing.UIManager;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Component;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Line2D;
import java.awt.geom.Path2D;
import java.util.function.Supplier;

/** Small vector icons for the console's toolbar, in the JetBrains style. Colors follow the current theme. */
final class ConsoleIcons {

    private ConsoleIcons() {
    }

    @FunctionalInterface
    private interface Painter {
        void paint(Graphics2D g, Color base);
    }

    static Icon clear() {
        return icon((g, base) -> {
            g.setColor(base);
            Path2D can = new Path2D.Float();
            can.moveTo(4, 4.5);
            can.lineTo(5, 14.5);
            can.lineTo(11, 14.5);
            can.lineTo(12, 4.5);
            g.draw(can);
            g.draw(new Line2D.Float(2.5f, 4.5f, 13.5f, 4.5f));
            g.draw(new Line2D.Float(6.5f, 2, 9.5f, 2));
            g.draw(new Line2D.Float(6.8f, 7, 7.2f, 12));
            g.draw(new Line2D.Float(9.2f, 7, 8.8f, 12));
        });
    }

    static Icon scrollToEnd() {
        return icon((g, base) -> {
            g.setColor(base);
            g.draw(new Line2D.Float(8, 2, 8, 11));
            Path2D head = new Path2D.Float();
            head.moveTo(4.5, 7.5);
            head.lineTo(8, 11);
            head.lineTo(11.5, 7.5);
            g.draw(head);
            g.draw(new Line2D.Float(3, 14, 13, 14));
        });
    }

    static Icon softWrap() {
        return icon((g, base) -> {
            g.setColor(base);
            g.draw(new Line2D.Float(2, 3.5f, 14, 3.5f));
            Path2D wrap = new Path2D.Float();
            wrap.moveTo(2, 8);
            wrap.lineTo(12, 8);
            wrap.curveTo(15, 8, 15, 12.5, 12, 12.5);
            wrap.lineTo(8, 12.5);
            g.draw(wrap);
            Path2D head = new Path2D.Float();
            head.moveTo(10, 10.5);
            head.lineTo(8, 12.5);
            head.lineTo(10, 14.5);
            g.draw(head);
            g.draw(new Line2D.Float(2, 12.5f, 5, 12.5f));
        });
    }

    /** A circular arrow, like JetBrains' Rerun. */
    static Icon reload() {
        return icon((g, base) -> {
            g.setColor(base);
            g.draw(new java.awt.geom.Arc2D.Float(2.5f, 2.5f, 11, 11, 90, 270, java.awt.geom.Arc2D.OPEN));
            Path2D head = new Path2D.Float();
            head.moveTo(6, 0.5);
            head.lineTo(8.2, 2.5);
            head.lineTo(6, 4.5);
            g.draw(head);
        });
    }

    static Icon hide() {
        return icon((g, base) -> {
            g.setColor(base);
            g.draw(new Line2D.Float(3.5f, 8, 12.5f, 8));
        });
    }

    /** A filled dot, for the session indicator and the category toggles. */
    static Icon dot(Supplier<Color> color) {
        return new Icon() {
            @Override
            public void paintIcon(Component c, Graphics graphics, int x, int y) {
                Graphics2D g = (Graphics2D) graphics.create();
                try {
                    g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                    g.setColor(color.get());
                    g.fill(new Ellipse2D.Float(x + 2, y + 2, 6, 6));
                } finally {
                    g.dispose();
                }
            }

            @Override
            public int getIconWidth() {
                return 10;
            }

            @Override
            public int getIconHeight() {
                return 10;
            }
        };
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
                    painter.paint(g, base);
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
