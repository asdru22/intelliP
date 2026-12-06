package com.asdrucorp.intellip.ui;

import com.formdev.flatlaf.util.UIScale;

import javax.swing.JComponent;
import javax.swing.JPanel;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.geom.Area;
import java.awt.geom.RoundRectangle2D;

/**
 * A tool window or the editor area as a rounded panel on the window's canvas, when the theme asks for it
 * ({@code intelliP.island.arc} and {@code intelliP.island.canvas}); otherwise a plain container. The corners are
 * painted over in the canvas color after the content, so it is the painting origin of every repaint inside it.
 */
final class Island extends JPanel {

    private int arc;
    private Color canvas;

    Island(JComponent content) {
        super(new BorderLayout());
        add(content, BorderLayout.CENTER);
    }

    /** Rounds the corners by {@code arc} (diameter, unscaled) in front of {@code canvas}; 0 or null: square. */
    void setShape(int arc, Color canvas) {
        this.arc = arc;
        this.canvas = canvas;
        repaint();
    }

    @Override
    public boolean isPaintingOrigin() {
        return rounded();
    }

    @Override
    public void paint(Graphics g) {
        super.paint(g);
        if (!rounded()) {
            return;
        }
        Graphics2D g2 = (Graphics2D) g.create();
        try {
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            float d = UIScale.scale((float) arc);
            Area corners = new Area(new Rectangle(0, 0, getWidth(), getHeight()));
            corners.subtract(new Area(new RoundRectangle2D.Float(0, 0, getWidth(), getHeight(), d, d)));
            g2.setColor(canvas);
            g2.fill(corners);
        } finally {
            g2.dispose();
        }
    }

    private boolean rounded() {
        return arc > 0 && canvas != null;
    }
}
