package com.asdrucorp.intellip.ui.pixelart;

import com.asdrucorp.intellip.presenter.PixelEditorView.Option;
import com.asdrucorp.intellip.presenter.PixelEditorView.Tool;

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
import java.awt.geom.Rectangle2D;
import java.awt.geom.RoundRectangle2D;
import java.util.function.Consumer;

/**
 * The 16×16 icons of the pixel editor (tools, options, layer and palette actions), drawn as outlines in the JetBrains
 * style. Their color follows the theme ({@code Actions.Grey}, or the label color).
 */
public final class PixelArtIcons {

    private PixelArtIcons() {
    }

    public static Icon tool(Tool tool) {
        return switch (tool) {
            case PENCIL -> icon(g -> {
                Path2D body = new Path2D.Double();
                body.moveTo(3, 13);
                body.lineTo(3.6, 10.4);
                body.lineTo(11, 3);
                body.lineTo(13, 5);
                body.lineTo(5.6, 12.4);
                body.closePath();
                g.draw(body);
                g.draw(new Line2D.Double(9.5, 4.5, 11.5, 6.5));
            });
            case ERASER -> icon(g -> {
                Path2D body = new Path2D.Double();
                body.moveTo(6, 13);
                body.lineTo(2.5, 9.5);
                body.lineTo(9, 3);
                body.lineTo(13.5, 7.5);
                body.lineTo(8, 13);
                body.closePath();
                g.draw(body);
                g.draw(new Line2D.Double(5, 7, 9.5, 11.5));
                g.draw(new Line2D.Double(8, 13, 14, 13));
            });
            case FILL -> icon(g -> {
                Path2D bucket = new Path2D.Double();
                bucket.moveTo(2.5, 7.5);
                bucket.lineTo(7.5, 2.5);
                bucket.lineTo(12.5, 7.5);
                bucket.lineTo(7.5, 12.5);
                bucket.closePath();
                g.draw(bucket);
                g.draw(new Line2D.Double(2.5, 7.5, 12.5, 7.5));
                g.fill(new Ellipse2D.Double(12, 10, 2.6, 3.6));
            });
            case EYEDROPPER -> icon(g -> {
                g.draw(new Line2D.Double(3, 13, 9, 7));
                g.draw(new Line2D.Double(7, 5, 11, 9));
                g.fill(new RoundRectangle2D.Double(9.2, 2.2, 4.6, 4.6, 3, 3));
                g.draw(new Line2D.Double(2.5, 13.5, 3.5, 12.5));
            });
            case LINE -> icon(g -> {
                g.draw(new Line2D.Double(4, 12, 12, 4));
                g.fill(new Rectangle2D.Double(2, 11, 3, 3));
                g.fill(new Rectangle2D.Double(11, 2, 3, 3));
            });
            case SELECT -> icon(g -> {
                g.setStroke(new BasicStroke(1.2f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER, 10,
                        new float[]{2, 1.6f}, 0));
                g.draw(new Rectangle2D.Double(2.5, 3.5, 11, 9));
            });
            case WAND -> icon(g -> {
                g.draw(new Line2D.Double(3, 13, 9.5, 6.5));
                star(g, 11.5, 4.5, 3);
            });
            case MOVE -> icon(g -> {
                g.draw(new Line2D.Double(8, 2, 8, 14));
                g.draw(new Line2D.Double(2, 8, 14, 8));
                arrowHead(g, 8, 2, 0, -1);
                arrowHead(g, 8, 14, 0, 1);
                arrowHead(g, 2, 8, -1, 0);
                arrowHead(g, 14, 8, 1, 0);
            });
            case SLICE -> icon(g -> {
                g.setStroke(new BasicStroke(1.2f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER, 10,
                        new float[]{2, 1.6f}, 0));
                g.draw(new Line2D.Double(8, 1.5, 8, 14.5));
                g.draw(new Line2D.Double(1.5, 8, 14.5, 8));
                g.setStroke(new BasicStroke(1.2f));
                g.draw(new Rectangle2D.Double(2.5, 2.5, 11, 11));
            });
        };
    }

    public static Icon option(Option option) {
        return switch (option) {
            case PIXEL_PERFECT -> icon(g -> {
                g.fill(new Rectangle2D.Double(2, 11, 3, 3));
                g.fill(new Rectangle2D.Double(5, 8, 3, 3));
                g.fill(new Rectangle2D.Double(8, 5, 3, 3));
                g.fill(new Rectangle2D.Double(11, 2, 3, 3));
            });
            case MIRROR_X -> icon(g -> {
                dashedAxis(g, 8, 1.5, 8, 14.5);
                triangle(g, 6, 3, 6, 13, 1.5, 13);
                triangle(g, 10, 3, 10, 13, 14.5, 13);
            });
            case MIRROR_Y -> icon(g -> {
                dashedAxis(g, 1.5, 8, 14.5, 8);
                triangle(g, 3, 6, 13, 6, 13, 1.5);
                triangle(g, 3, 10, 13, 10, 13, 14.5);
            });
            case CONTIGUOUS -> icon(g -> {
                g.draw(new Rectangle2D.Double(2.5, 2.5, 5, 5));
                g.draw(new Rectangle2D.Double(7.5, 7.5, 5, 5));
                g.fill(new Rectangle2D.Double(2.5, 2.5, 5, 5));
                g.fill(new Rectangle2D.Double(7.5, 7.5, 5, 5));
            });
        };
    }

    public static Icon undo() {
        return icon(g -> {
            g.draw(new java.awt.geom.Arc2D.Double(4, 4, 9, 8, 90, -200, java.awt.geom.Arc2D.OPEN));
            g.draw(new Line2D.Double(3, 8, 8.5, 4));
            arrowHead(g, 4, 6, -1, 0.4);
        });
    }

    public static Icon redo() {
        return icon(g -> {
            g.draw(new java.awt.geom.Arc2D.Double(3, 4, 9, 8, 90, 200, java.awt.geom.Arc2D.OPEN));
            g.draw(new Line2D.Double(13, 8, 7.5, 4));
            arrowHead(g, 12, 6, 1, 0.4);
        });
    }

    public static Icon flip(boolean horizontal) {
        return horizontal ? icon(g -> {
            dashedAxis(g, 8, 1.5, 8, 14.5);
            triangle(g, 6, 4, 6, 12, 2, 12);
            g.draw(arrow(10, 8, 14, 8));
            arrowHead(g, 14, 8, 1, 0);
        }) : icon(g -> {
            dashedAxis(g, 1.5, 8, 14.5, 8);
            triangle(g, 4, 6, 12, 6, 12, 2);
            g.draw(arrow(8, 10, 8, 14));
            arrowHead(g, 8, 14, 0, 1);
        });
    }

    public static Icon canvasSize() {
        return icon(g -> {
            g.draw(new Line2D.Double(4.5, 1.5, 4.5, 11.5));
            g.draw(new Line2D.Double(4.5, 11.5, 14.5, 11.5));
            g.draw(new Line2D.Double(1.5, 4.5, 11.5, 4.5));
            g.draw(new Line2D.Double(11.5, 4.5, 11.5, 14.5));
        });
    }

    public static Icon grid() {
        return icon(g -> {
            g.draw(new Rectangle2D.Double(2.5, 2.5, 11, 11));
            g.draw(new Line2D.Double(6.2, 2.5, 6.2, 13.5));
            g.draw(new Line2D.Double(9.8, 2.5, 9.8, 13.5));
            g.draw(new Line2D.Double(2.5, 6.2, 13.5, 6.2));
            g.draw(new Line2D.Double(2.5, 9.8, 13.5, 9.8));
        });
    }

    public static Icon zoomFit() {
        return icon(g -> {
            corner(g, 2.5, 2.5, 1, 1);
            corner(g, 13.5, 2.5, -1, 1);
            corner(g, 2.5, 13.5, 1, -1);
            corner(g, 13.5, 13.5, -1, -1);
            g.draw(new Rectangle2D.Double(5.5, 5.5, 5, 5));
        });
    }

    public static Icon zoomActual() {
        return icon(g -> {
            g.setFont(g.getFont().deriveFont(java.awt.Font.BOLD, 8.5f));
            g.drawString("1:1", 1.5f, 11);
        });
    }

    public static Icon add() {
        return icon(g -> {
            g.draw(new Line2D.Double(8, 3, 8, 13));
            g.draw(new Line2D.Double(3, 8, 13, 8));
        });
    }

    public static Icon remove() {
        return icon(g -> g.draw(new Line2D.Double(3, 8, 13, 8)));
    }

    public static Icon duplicate() {
        return icon(g -> {
            g.draw(new Rectangle2D.Double(2.5, 5.5, 8, 8));
            g.draw(new Line2D.Double(5.5, 2.5, 13.5, 2.5));
            g.draw(new Line2D.Double(13.5, 2.5, 13.5, 10.5));
        });
    }

    public static Icon mergeDown() {
        return icon(g -> {
            g.draw(new Line2D.Double(8, 2, 8, 10));
            arrowHead(g, 8, 10, 0, 1);
            g.draw(new Line2D.Double(2.5, 13.5, 13.5, 13.5));
        });
    }

    public static Icon up() {
        return icon(g -> {
            g.draw(new Line2D.Double(8, 3, 8, 13));
            arrowHead(g, 8, 3, 0, -1);
        });
    }

    public static Icon down() {
        return icon(g -> {
            g.draw(new Line2D.Double(8, 3, 8, 13));
            arrowHead(g, 8, 13, 0, 1);
        });
    }

    public static Icon sort() {
        return icon(g -> {
            g.draw(new Line2D.Double(2.5, 4.5, 13.5, 4.5));
            g.draw(new Line2D.Double(2.5, 8, 10, 8));
            g.draw(new Line2D.Double(2.5, 11.5, 6.5, 11.5));
        });
    }

    public static Icon fromImage() {
        return icon(g -> {
            g.draw(new Rectangle2D.Double(1.5, 2.5, 13, 11));
            Path2D hill = new Path2D.Double();
            hill.moveTo(1.5, 13.5);
            hill.lineTo(6, 8);
            hill.lineTo(9, 11);
            hill.lineTo(11, 9);
            hill.lineTo(14.5, 13.5);
            g.draw(hill);
            g.fill(new Ellipse2D.Double(10, 4.5, 2.6, 2.6));
        });
    }

    public static Icon open() {
        return icon(g -> {
            Path2D folder = new Path2D.Double();
            folder.moveTo(1.5, 13.5);
            folder.lineTo(1.5, 3.5);
            folder.lineTo(6, 3.5);
            folder.lineTo(7.5, 5.5);
            folder.lineTo(14.5, 5.5);
            folder.lineTo(14.5, 13.5);
            folder.closePath();
            g.draw(folder);
        });
    }

    /** A floppy-less "save": a tray with an arrow down into it. */
    public static Icon save() {
        return icon(g -> {
            g.draw(new Line2D.Double(8, 2, 8, 10));
            arrowHead(g, 8, 10, 0, 1);
            Path2D tray = new Path2D.Double();
            tray.moveTo(2.5, 10.5);
            tray.lineTo(2.5, 13.5);
            tray.lineTo(13.5, 13.5);
            tray.lineTo(13.5, 10.5);
            g.draw(tray);
        });
    }

    /** Saved palettes: a row of three swatches above a list line. */
    public static Icon palettes() {
        return icon(g -> {
            g.draw(new Rectangle2D.Double(1.5, 3.5, 3.5, 3.5));
            g.fill(new Rectangle2D.Double(6.25, 3.5, 3.5, 3.5));
            g.draw(new Rectangle2D.Double(11, 3.5, 3.5, 3.5));
            g.fill(new Rectangle2D.Double(1.5, 9.5, 3.5, 3.5));
            g.draw(new Rectangle2D.Double(6.25, 9.5, 3.5, 3.5));
            g.fill(new Rectangle2D.Double(11, 9.5, 3.5, 3.5));
        });
    }

    /** A labelled outline: slice outlines and names on the canvas. */
    public static Icon sliceOutlines() {
        return icon(g -> {
            g.draw(new Rectangle2D.Double(2.5, 2.5, 11, 11));
            g.fill(new Rectangle2D.Double(2.5, 2.5, 7, 3.5));
            g.draw(new Line2D.Double(5, 10.5, 11, 10.5));
        });
    }

    /** Scissors: cut the slices out. */
    public static Icon cut() {
        return icon(g -> {
            g.draw(new Ellipse2D.Double(1.5, 9.5, 4, 4));
            g.draw(new Ellipse2D.Double(10.5, 9.5, 4, 4));
            g.draw(new Line2D.Double(4.8, 9.8, 11, 2));
            g.draw(new Line2D.Double(11.2, 9.8, 5, 2));
        });
    }

    /** A grid with a plus: one slice per filled cell. */
    public static Icon sliceGrid() {
        return icon(g -> {
            g.draw(new Rectangle2D.Double(1.5, 1.5, 9, 9));
            g.draw(new Line2D.Double(6, 1.5, 6, 10.5));
            g.draw(new Line2D.Double(1.5, 6, 10.5, 6));
            g.draw(new Line2D.Double(12.5, 9.5, 12.5, 15));
            g.draw(new Line2D.Double(9.75, 12.25, 15.25, 12.25));
        });
    }

    public static Icon swap() {
        return icon(g -> {
            g.draw(new java.awt.geom.Arc2D.Double(3, 3, 10, 10, 90, -90, java.awt.geom.Arc2D.OPEN));
            arrowHead(g, 4, 3.2, -1, 0);
            arrowHead(g, 12.8, 12, 0, 1);
        });
    }

    /** An open eye, or a struck-through one for hidden layers. */
    public static Icon eye(boolean open) {
        return icon(g -> {
            Path2D eye = new Path2D.Double();
            eye.moveTo(1.5, 8);
            eye.quadTo(8, 1.5, 14.5, 8);
            eye.quadTo(8, 14.5, 1.5, 8);
            if (open) {
                g.draw(eye);
                g.fill(new Ellipse2D.Double(6, 6, 4, 4));
            } else {
                g.setColor(new Color(g.getColor().getRed(), g.getColor().getGreen(), g.getColor().getBlue(), 110));
                g.draw(eye);
                g.draw(new Line2D.Double(3, 13, 13, 3));
            }
        });
    }

    private static Line2D arrow(double x0, double y0, double x1, double y1) {
        return new Line2D.Double(x0, y0, x1, y1);
    }

    private static void arrowHead(Graphics2D g, double x, double y, double dx, double dy) {
        double length = Math.hypot(dx, dy);
        double ux = dx / length;
        double uy = dy / length;
        double size = 2.6;
        Path2D head = new Path2D.Double();
        head.moveTo(x - ux * size - uy * size, y - uy * size + ux * size);
        head.lineTo(x, y);
        head.lineTo(x - ux * size + uy * size, y - uy * size - ux * size);
        g.draw(head);
    }

    private static void corner(Graphics2D g, double x, double y, double dx, double dy) {
        g.draw(new Line2D.Double(x, y, x + 3 * dx, y));
        g.draw(new Line2D.Double(x, y, x, y + 3 * dy));
    }

    private static void dashedAxis(Graphics2D g, double x0, double y0, double x1, double y1) {
        Graphics2D dashed = (Graphics2D) g.create();
        dashed.setStroke(new BasicStroke(1f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER, 10, new float[]{1.5f, 1.5f}, 0));
        dashed.draw(new Line2D.Double(x0, y0, x1, y1));
        dashed.dispose();
    }

    private static void triangle(Graphics2D g, double x0, double y0, double x1, double y1, double x2, double y2) {
        Path2D path = new Path2D.Double();
        path.moveTo(x0, y0);
        path.lineTo(x1, y1);
        path.lineTo(x2, y2);
        path.closePath();
        g.draw(path);
    }

    private static void star(Graphics2D g, double cx, double cy, double r) {
        g.draw(new Line2D.Double(cx - r, cy, cx + r, cy));
        g.draw(new Line2D.Double(cx, cy - r, cx, cy + r));
        g.draw(new Line2D.Double(cx - r * 0.6, cy - r * 0.6, cx + r * 0.6, cy + r * 0.6));
        g.draw(new Line2D.Double(cx - r * 0.6, cy + r * 0.6, cx + r * 0.6, cy - r * 0.6));
    }

    private static Icon icon(Consumer<Graphics2D> painter) {
        return new Icon() {
            @Override
            public void paintIcon(Component c, Graphics graphics, int x, int y) {
                Graphics2D g = (Graphics2D) graphics.create();
                try {
                    g.translate(x, y);
                    g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                    g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
                    g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
                    g.setStroke(new BasicStroke(1.2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                    g.setColor(color(c));
                    painter.accept(g);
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
        Color label = UIManager.getColor("Label.foreground");
        return label != null ? label : Color.GRAY;
    }
}
