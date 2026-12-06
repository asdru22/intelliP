package com.asdrucorp.intellip.ui.pixelart;

import com.asdrucorp.intellip.pixelart.Pixels;
import com.formdev.flatlaf.FlatClientProperties;

import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.Graphics2D;
import java.awt.Graphics;
import java.awt.RenderingHints;
import java.awt.TexturePaint;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.MouseWheelEvent;
import java.awt.geom.AffineTransform;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;

/**
 * The image small, as it shows in game: at the largest whole zoom that fits (1× at least), or scaled down smoothly when
 * even 1× is too large. Follows every stroke, so the effect of a change shows while zoomed in on the canvas. The mouse
 * wheel zooms it and dragging pans it, like the canvas; a double-click fits it again.
 */
final class PreviewPanel extends JPanel {

    private static final int PICTURE_HEIGHT = 112;

    private final JLabel scaleLabel = new JLabel(" ");
    private final Picture picture = new Picture();

    PreviewPanel() {
        super(new BorderLayout(0, 4));
        setOpaque(false);
        JLabel title = new JLabel("Preview");
        title.putClientProperty(FlatClientProperties.STYLE_CLASS, "h4");
        scaleLabel.putClientProperty(FlatClientProperties.STYLE_CLASS, "small");
        scaleLabel.setForeground(UIManager.getColor("Label.disabledForeground"));
        scaleLabel.setHorizontalAlignment(JLabel.RIGHT);
        // Its text changes while painting, so it never needs a layout.
        scaleLabel.setPreferredSize(new Dimension(48, scaleLabel.getPreferredSize().height));
        JPanel header = new JPanel(new BorderLayout());
        header.setOpaque(false);
        header.add(title, BorderLayout.WEST);
        header.add(scaleLabel, BorderLayout.EAST);
        add(header, BorderLayout.NORTH);
        add(picture, BorderLayout.CENTER);
    }

    /** Too squeezed to show a picture under its title: nothing shows. */
    @Override
    public void paint(Graphics g) {
        if (getHeight() >= 48) {
            super.paint(g);
        }
    }

    /** Gives way first when the side column is short of room, down to nothing. */
    @Override
    public Dimension getMinimumSize() {
        return new Dimension(0, 0);
    }

    void showImage(Pixels pixels) {
        if (picture.image == null || picture.image.getWidth() != pixels.width()
                || picture.image.getHeight() != pixels.height()) {
            picture.image = new BufferedImage(pixels.width(), pixels.height(), BufferedImage.TYPE_INT_ARGB);
            // Another size: back to showing all of it.
            picture.fitted = true;
        }
        picture.image.setRGB(0, 0, pixels.width(), pixels.height(), pixels.argb(), 0, pixels.width());
        picture.repaint();
    }

    void setColors(Color background, boolean dark) {
        picture.background = background;
        picture.checkerLight = dark ? new Color(0x6B6B6B) : new Color(0xFFFFFF);
        picture.checkerDark = dark ? new Color(0x555555) : new Color(0xD6D6D6);
        picture.repaint();
    }

    /**
     * The picture: fitted until the mouse wheel zooms it (anchored at the mouse, like the canvas) or a drag pans it
     * (any button, or Shift+wheel sideways); a double-click fits it again.
     */
    private final class Picture extends JComponent {
        private static final double[] ZOOMS = {0.125, 0.25, 0.5, 1, 2, 3, 4, 5, 6, 8, 10, 12, 16, 20, 24, 32, 48, 64};

        BufferedImage image;
        Color background = new Color(0x2B2B2B);
        Color checkerLight = new Color(0x6B6B6B);
        Color checkerDark = new Color(0x555555);
        /** Whether the image is shown whole, centered; else at {@link #zoom} from {@link #originX}, {@link #originY}. */
        boolean fitted = true;
        private double zoom = 1;
        private double originX;
        private double originY;
        private int dragX;
        private int dragY;

        Picture() {
            setToolTipText("Scroll to zoom, drag to pan, double-click to fit");
            MouseAdapter mouse = new MouseAdapter() {
                @Override
                public void mousePressed(MouseEvent e) {
                    if (e.getClickCount() == 2 && SwingUtilities.isLeftMouseButton(e)) {
                        fitted = true;
                        repaint();
                        return;
                    }
                    unfit();
                    dragX = e.getX();
                    dragY = e.getY();
                    setCursor(Cursor.getPredefinedCursor(Cursor.MOVE_CURSOR));
                }

                @Override
                public void mouseDragged(MouseEvent e) {
                    if (image == null) {
                        return;
                    }
                    originX += e.getX() - dragX;
                    originY += e.getY() - dragY;
                    dragX = e.getX();
                    dragY = e.getY();
                    repaint();
                }

                @Override
                public void mouseReleased(MouseEvent e) {
                    setCursor(Cursor.getDefaultCursor());
                }

                @Override
                public void mouseWheelMoved(MouseWheelEvent e) {
                    if (image == null) {
                        return;
                    }
                    unfit();
                    if (e.isShiftDown()) {
                        originX -= e.getWheelRotation() * 16;
                        repaint();
                        return;
                    }
                    zoomAt(e.getWheelRotation() < 0 ? 1 : -1, e.getX(), e.getY());
                }
            };
            addMouseListener(mouse);
            addMouseMotionListener(mouse);
            addMouseWheelListener(mouse);
        }

        @Override
        public Dimension getPreferredSize() {
            return new Dimension(100, PICTURE_HEIGHT);
        }

        @Override
        public Dimension getMinimumSize() {
            return new Dimension(1, 0);
        }

        /** The zoom that shows the whole image: whole numbers when it fits at 1×. */
        private double fitScale() {
            int room = 8;
            double fit = Math.min((getWidth() - room) / (double) image.getWidth(),
                    (getHeight() - room) / (double) image.getHeight());
            return fit >= 1 ? Math.floor(fit) : fit;
        }

        /** Takes over the fitted zoom and position, so zooming and panning start from what shows. */
        private void unfit() {
            if (!fitted || image == null) {
                return;
            }
            zoom = fitScale();
            originX = Math.round((getWidth() - image.getWidth() * zoom) / 2);
            originY = Math.round((getHeight() - image.getHeight() * zoom) / 2);
            fitted = false;
        }

        /** One zoom level in ({@code direction} 1) or out (-1), keeping the image point under {@code (x, y)} put. */
        private void zoomAt(int direction, int x, int y) {
            double next = zoom;
            if (direction > 0) {
                for (double level : ZOOMS) {
                    if (level > zoom + 1e-9) {
                        next = level;
                        break;
                    }
                }
            } else {
                for (int i = ZOOMS.length - 1; i >= 0; i--) {
                    if (ZOOMS[i] < zoom - 1e-9) {
                        next = ZOOMS[i];
                        break;
                    }
                }
            }
            if (next == zoom) {
                return;
            }
            double imageX = (x - originX) / zoom;
            double imageY = (y - originY) / zoom;
            zoom = next;
            originX = Math.round(x - imageX * zoom);
            originY = Math.round(y - imageY * zoom);
            repaint();
        }

        @Override
        protected void paintComponent(Graphics graphics) {
            Graphics2D g = (Graphics2D) graphics.create();
            try {
                g.setColor(background);
                g.fillRect(0, 0, getWidth(), getHeight());
                if (image == null || getWidth() <= 8 || getHeight() <= 16) {
                    return;
                }
                double scale = fitted ? fitScale() : zoom;
                double width = image.getWidth() * scale;
                double height = image.getHeight() * scale;
                double x = fitted ? Math.round((getWidth() - width) / 2) : originX;
                double y = fitted ? Math.round((getHeight() - height) / 2) : originY;
                int cell = 4;
                BufferedImage checker = new BufferedImage(cell * 2, cell * 2, BufferedImage.TYPE_INT_RGB);
                Graphics2D cg = checker.createGraphics();
                cg.setColor(checkerLight);
                cg.fillRect(0, 0, cell * 2, cell * 2);
                cg.setColor(checkerDark);
                cg.fillRect(cell, 0, cell, cell);
                cg.fillRect(0, cell, cell, cell);
                cg.dispose();
                g.setPaint(new TexturePaint(checker, new Rectangle2D.Double(x, y, cell * 2, cell * 2)));
                g.fill(new Rectangle2D.Double(x, y, Math.max(1, width), Math.max(1, height)));
                g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, scale >= 1
                        ? RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR
                        : RenderingHints.VALUE_INTERPOLATION_BILINEAR);
                g.drawImage(image, new AffineTransform(scale, 0, 0, scale, x, y), null);
                String text = scale >= 1 && scale == Math.rint(scale) ? (int) scale + "×"
                        : Math.round(scale * 100) + "%";
                if (!text.equals(scaleLabel.getText())) {
                    scaleLabel.setText(text);
                }
            } finally {
                g.dispose();
            }
        }
    }
}
