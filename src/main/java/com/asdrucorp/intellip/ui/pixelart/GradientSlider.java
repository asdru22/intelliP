package com.asdrucorp.intellip.ui.pixelart;

import javax.swing.JComponent;
import javax.swing.UIManager;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.geom.RoundRectangle2D;
import java.util.function.DoubleToIntFunction;

/**
 * A horizontal slider whose track shows the colors its values give (for example the S track runs from gray to the full
 * hue), over a checkerboard so alpha shows. Reports values while dragged ({@code adjusting} true) and on release.
 */
final class GradientSlider extends JComponent {

    interface Listener {
        void changed(int value, boolean adjusting);
    }

    private static final int THUMB = 3;

    private final int max;
    /** The color at a position {@code t} in {@code [0, 1]} along the track. */
    private final DoubleToIntFunction track;
    private final Listener listener;
    private int value;

    GradientSlider(int max, DoubleToIntFunction track, Listener listener) {
        this.max = max;
        this.track = track;
        this.listener = listener;
        setPreferredSize(new Dimension(120, 16));
        setMinimumSize(new Dimension(40, 16));
        MouseAdapter mouse = new MouseAdapter() {
            @Override
            public void mousePressed(MouseEvent e) {
                update(e, true);
            }

            @Override
            public void mouseDragged(MouseEvent e) {
                update(e, true);
            }

            @Override
            public void mouseReleased(MouseEvent e) {
                update(e, false);
            }
        };
        addMouseListener(mouse);
        addMouseMotionListener(mouse);
    }

    private void update(MouseEvent e, boolean adjusting) {
        int width = Math.max(1, getWidth() - 2 * THUMB);
        int newValue = (int) Math.round(Math.clamp((e.getX() - THUMB) / (double) width, 0, 1) * max);
        value = newValue;
        repaint();
        listener.changed(newValue, adjusting);
    }

    void setValue(int newValue) {
        if (value != newValue) {
            value = Math.clamp(newValue, 0, max);
        }
        repaint();
    }

    @Override
    protected void paintComponent(Graphics graphics) {
        Graphics2D g = (Graphics2D) graphics.create();
        try {
            int x0 = THUMB;
            int width = Math.max(1, getWidth() - 2 * THUMB);
            int top = 3;
            int height = getHeight() - 6;
            ColorPanel.paintChecker(g, x0, top, width, height, 4);
            for (int i = 0; i < width; i++) {
                g.setColor(new Color(track.applyAsInt(i / (double) Math.max(1, width - 1)), true));
                g.fillRect(x0 + i, top, 1, height);
            }
            Color border = UIManager.getColor("Component.borderColor");
            g.setColor(border != null ? border : Color.GRAY);
            g.drawRect(x0, top, width - 1, height - 1);

            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            double x = x0 + value / (double) max * (width - 1);
            RoundRectangle2D thumb = new RoundRectangle2D.Double(x - THUMB, 0.5, THUMB * 2, getHeight() - 1, 3, 3);
            g.setStroke(new BasicStroke(2.5f));
            g.setColor(new Color(0, 0, 0, 170));
            g.draw(thumb);
            g.setStroke(new BasicStroke(1.2f));
            g.setColor(Color.WHITE);
            g.draw(thumb);
        } finally {
            g.dispose();
        }
    }
}
