package com.asdrucorp.intellip.ui.pixelart;

import com.asdrucorp.intellip.pixelart.Colors;

import javax.swing.JComponent;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.geom.Ellipse2D;
import java.awt.image.BufferedImage;

/**
 * A hue ring around a saturation/value square, like the color wheels of paint programs. Dragging on the ring changes
 * the hue, dragging in the square the saturation (left to right) and value (bottom to top).
 */
final class ColorWheel extends JComponent {

    interface Listener {
        void changed(double hue, double saturation, double value, boolean adjusting);
    }

    private static final int RING = 14;

    private final Listener listener;
    private double hue;
    private double saturation;
    private double value;
    /** What the press grabbed: 1 = ring, 2 = square, 0 = nothing. */
    private int dragging;

    private BufferedImage ring;
    private BufferedImage square;
    private double squareHue = -1;
    private int squareSize = -1;

    ColorWheel(Listener listener) {
        this.listener = listener;
        setPreferredSize(new Dimension(150, 150));
        setMinimumSize(new Dimension(120, 120));
        MouseAdapter mouse = new MouseAdapter() {
            @Override
            public void mousePressed(MouseEvent e) {
                double distance = Math.hypot(e.getX() - centerX(), e.getY() - centerY());
                double outer = radius();
                if (distance > outer - RING - 2 && distance <= outer + 2) {
                    dragging = 1;
                } else if (squareBounds().contains(e.getPoint())) {
                    dragging = 2;
                } else {
                    dragging = 0;
                }
                update(e, true);
            }

            @Override
            public void mouseDragged(MouseEvent e) {
                update(e, true);
            }

            @Override
            public void mouseReleased(MouseEvent e) {
                update(e, false);
                dragging = 0;
            }
        };
        addMouseListener(mouse);
        addMouseMotionListener(mouse);
    }

    private void update(MouseEvent e, boolean adjusting) {
        if (dragging == 1) {
            double angle = Math.toDegrees(Math.atan2(centerY() - e.getY(), e.getX() - centerX()));
            hue = Colors.normalizeHue(angle);
        } else if (dragging == 2) {
            java.awt.Rectangle box = squareBounds();
            saturation = Math.clamp((e.getX() - box.x) / (double) Math.max(1, box.width - 1), 0, 1);
            value = Math.clamp(1 - (e.getY() - box.y) / (double) Math.max(1, box.height - 1), 0, 1);
        } else {
            return;
        }
        repaint();
        listener.changed(hue, saturation, value, adjusting);
    }

    void setHsv(double newHue, double newSaturation, double newValue) {
        hue = newHue;
        saturation = newSaturation;
        value = newValue;
        repaint();
    }

    private double centerX() {
        return getWidth() / 2.0;
    }

    private double centerY() {
        return getHeight() / 2.0;
    }

    private double radius() {
        return Math.min(getWidth(), getHeight()) / 2.0 - 2;
    }

    private java.awt.Rectangle squareBounds() {
        double inner = radius() - RING - 3;
        int side = (int) Math.floor(inner * Math.sqrt(2)) - 2;
        return new java.awt.Rectangle((int) Math.round(centerX() - side / 2.0), (int) Math.round(centerY() - side / 2.0),
                side, side);
    }

    @Override
    protected void paintComponent(Graphics graphics) {
        Graphics2D g = (Graphics2D) graphics.create();
        try {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            // Images are drawn at the screen's resolution, so they stay sharp on HiDPI screens.
            double scale = Math.max(1, g.getTransform().getScaleX());
            int size = (int) Math.ceil(radius() * 2);
            int ringPixels = (int) Math.ceil(size * scale);
            if (ring == null || ring.getWidth() != ringPixels) {
                ring = ring(ringPixels, RING * scale);
            }
            int x0 = (int) Math.round(centerX() - size / 2.0);
            int y0 = (int) Math.round(centerY() - size / 2.0);
            g.drawImage(ring, x0, y0, size, size, null);

            java.awt.Rectangle box = squareBounds();
            if (box.width > 0) {
                int squarePixels = (int) Math.ceil(box.width * scale);
                if (square == null || squareHue != hue || squareSize != squarePixels) {
                    square = square(squarePixels, hue);
                    squareHue = hue;
                    squareSize = squarePixels;
                }
                g.drawImage(square, box.x, box.y, box.width, box.height, null);
            }

            double angle = Math.toRadians(hue);
            double markerRadius = radius() - RING / 2.0;
            double hx = centerX() + Math.cos(angle) * markerRadius;
            double hy = centerY() - Math.sin(angle) * markerRadius;
            marker(g, hx, hy, RING / 2.0 + 1);

            double sx = box.x + saturation * (box.width - 1);
            double sy = box.y + (1 - value) * (box.height - 1);
            marker(g, sx, sy, 4.5);
        } finally {
            g.dispose();
        }
    }

    private static void marker(Graphics2D g, double x, double y, double r) {
        Ellipse2D circle = new Ellipse2D.Double(x - r, y - r, 2 * r, 2 * r);
        g.setStroke(new BasicStroke(3f));
        g.setColor(new Color(0, 0, 0, 150));
        g.draw(circle);
        g.setStroke(new BasicStroke(1.5f));
        g.setColor(Color.WHITE);
        g.draw(circle);
    }

    private static BufferedImage ring(int size, double ringWidth) {
        BufferedImage image = new BufferedImage(Math.max(1, size), Math.max(1, size), BufferedImage.TYPE_INT_ARGB);
        double c = size / 2.0;
        double outer = size / 2.0;
        double inner = outer - ringWidth;
        for (int y = 0; y < size; y++) {
            for (int x = 0; x < size; x++) {
                double dx = x + 0.5 - c;
                double dy = c - (y + 0.5);
                double distance = Math.hypot(dx, dy);
                if (distance < inner - 1 || distance > outer) {
                    continue;
                }
                double alpha = Math.min(1, Math.min(outer - distance, distance - inner + 1));
                int color = Colors.fromHsv(new Colors.Hsv(Colors.normalizeHue(Math.toDegrees(Math.atan2(dy, dx))), 1, 1),
                        (int) Math.round(255 * Math.clamp(alpha, 0, 1)));
                image.setRGB(x, y, color);
            }
        }
        return image;
    }

    private static BufferedImage square(int side, double hue) {
        BufferedImage image = new BufferedImage(side, side, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < side; y++) {
            double v = 1 - y / (double) Math.max(1, side - 1);
            for (int x = 0; x < side; x++) {
                double s = x / (double) Math.max(1, side - 1);
                image.setRGB(x, y, Colors.fromHsv(new Colors.Hsv(hue, s, v), 255));
            }
        }
        return image;
    }
}
