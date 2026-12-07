package com.asdrucorp.intellip.ui.pixelart;

import com.asdrucorp.intellip.pixelart.Pixels;
import com.asdrucorp.intellip.pixelart.Selection;
import com.asdrucorp.intellip.presenter.PixelEditorView.Button;
import com.asdrucorp.intellip.presenter.PixelEditorView.Modifiers;
import com.asdrucorp.intellip.presenter.PixelEditorView.SliceRow;

import javax.swing.AbstractAction;
import javax.swing.JComponent;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import javax.swing.UIManager;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.Shape;
import java.awt.TexturePaint;
import java.awt.event.ActionEvent;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.MouseWheelEvent;
import java.awt.geom.AffineTransform;
import java.awt.geom.Path2D;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.util.List;
import java.util.OptionalInt;

/**
 * The drawing surface: the image zoomed with sharp pixels over a checkerboard, a pixel grid, the selection's marching
 * ants and the brush outline. Zoom (mouse wheel, anchored at the mouse) and panning (middle button, or Space and the left
 * button) are its own; every other press, drag and release goes to the {@link Gestures} in image pixel coordinates.
 */
final class PixelCanvas extends JComponent {

    interface Gestures {
        void press(int x, int y, Button button, Modifiers modifiers);

        void drag(int x, int y);

        void release(int x, int y);

        /** The mouse is over pixel {@code (x, y)} (may be outside the image), or left the canvas ({@code inside} false). */
        void hover(int x, int y, boolean inside);

        /** The zoom changed. */
        void zoomed();
    }

    private static final double[] ZOOMS = {1, 2, 3, 4, 5, 6, 8, 10, 12, 16, 20, 24, 32, 40, 48, 64, 80, 96, 128};

    private final Gestures gestures;
    private BufferedImage image;
    private int imageWidth;
    private int imageHeight;
    /** The selection's outline in image units, or null for none. */
    private Path2D outline;
    private double zoom = 8;
    private double originX;
    private double originY;
    private boolean fitted;
    private boolean grid = true;
    private boolean tileGrid;
    /** The step of the tile grid: the sprite sheet's grid. */
    private int tileSize = 16;
    /** The slice tool is active: the tile grid and slices show whatever the toggles say. */
    private boolean slicing;
    private List<SliceRow> slices = List.of();
    private int selectedSlice = -1;
    /** Whether slice outlines and names are drawn over the image. */
    private boolean slicesShown = true;
    private int brushSize = 1;
    private boolean brushOutline = true;
    private int hoverX = Integer.MIN_VALUE;
    private int hoverY;

    private boolean spaceDown;
    /** The button of the gesture in progress, or 0. */
    private int gestureButton;
    private int panStartX;
    private int panStartY;
    private double panOriginX;
    private double panOriginY;
    private boolean panning;
    private float antsPhase;
    private final Timer ants = new Timer(120, _ -> {
        antsPhase = (antsPhase + 1) % 8;
        repaint();
    });

    private Color background = new Color(0x2B2B2B);
    private Color checkerLight = new Color(0x6B6B6B);
    private Color checkerDark = new Color(0x555555);
    private Color gridColor = new Color(255, 255, 255, 40);
    private Color tileColor = new Color(255, 255, 255, 90);
    private Color borderColor = new Color(0x4E5254);

    PixelCanvas(Gestures gestures) {
        this.gestures = gestures;
        setFocusable(true);
        setOpaque(true);
        setCursor(Cursor.getPredefinedCursor(Cursor.CROSSHAIR_CURSOR));
        MouseAdapter mouse = new MouseAdapter() {
            @Override
            public void mousePressed(MouseEvent e) {
                requestFocusInWindow();
                if (gestureButton != 0) {
                    return;
                }
                gestureButton = e.getButton();
                if (SwingUtilities.isMiddleMouseButton(e) || (spaceDown && SwingUtilities.isLeftMouseButton(e))) {
                    panning = true;
                    panStartX = e.getX();
                    panStartY = e.getY();
                    panOriginX = originX;
                    panOriginY = originY;
                    setCursor(Cursor.getPredefinedCursor(Cursor.MOVE_CURSOR));
                    return;
                }
                Button button = SwingUtilities.isRightMouseButton(e) ? Button.SECONDARY : Button.PRIMARY;
                gestures.press(imageX(e.getX()), imageY(e.getY()), button,
                        new Modifiers(e.isShiftDown(), e.isControlDown(), e.isAltDown()));
            }

            @Override
            public void mouseDragged(MouseEvent e) {
                if (panning) {
                    originX = panOriginX + e.getX() - panStartX;
                    originY = panOriginY + e.getY() - panStartY;
                    repaint();
                    return;
                }
                hover(e);
                if (gestureButton != 0) {
                    gestures.drag(imageX(e.getX()), imageY(e.getY()));
                }
            }

            @Override
            public void mouseReleased(MouseEvent e) {
                if (e.getButton() != gestureButton) {
                    return;
                }
                gestureButton = 0;
                if (panning) {
                    panning = false;
                    setCursor(Cursor.getPredefinedCursor(spaceDown ? Cursor.MOVE_CURSOR : Cursor.CROSSHAIR_CURSOR));
                    return;
                }
                gestures.release(imageX(e.getX()), imageY(e.getY()));
            }

            @Override
            public void mouseMoved(MouseEvent e) {
                hover(e);
            }

            @Override
            public void mouseExited(MouseEvent e) {
                hoverX = Integer.MIN_VALUE;
                gestures.hover(0, 0, false);
                repaint();
            }

            @Override
            public void mouseWheelMoved(MouseWheelEvent e) {
                if (e.isShiftDown()) {
                    originX -= e.getWheelRotation() * 32;
                    repaint();
                    return;
                }
                zoomAt(e.getWheelRotation() < 0 ? 1 : -1, e.getX(), e.getY());
            }
        };
        addMouseListener(mouse);
        addMouseMotionListener(mouse);
        addMouseWheelListener(mouse);
        addComponentListener(new ComponentAdapter() {
            @Override
            public void componentResized(ComponentEvent e) {
                if (!fitted) {
                    fit();
                }
            }
        });
        getInputMap(WHEN_FOCUSED).put(KeyStroke.getKeyStroke("pressed SPACE"), "space-down");
        getInputMap(WHEN_FOCUSED).put(KeyStroke.getKeyStroke("released SPACE"), "space-up");
        getActionMap().put("space-down", new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                if (!spaceDown) {
                    spaceDown = true;
                    setCursor(Cursor.getPredefinedCursor(Cursor.MOVE_CURSOR));
                }
            }
        });
        getActionMap().put("space-up", new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                spaceDown = false;
                if (!panning) {
                    setCursor(Cursor.getPredefinedCursor(Cursor.CROSSHAIR_CURSOR));
                }
            }
        });
        getInputMap(WHEN_FOCUSED).put(KeyStroke.getKeyStroke(KeyEvent.VK_EQUALS, InputEvent.CTRL_DOWN_MASK),
                "zoom-in");
        getInputMap(WHEN_FOCUSED).put(KeyStroke.getKeyStroke(KeyEvent.VK_MINUS, InputEvent.CTRL_DOWN_MASK),
                "zoom-out");
        getActionMap().put("zoom-in", new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                zoomAt(1, getWidth() / 2, getHeight() / 2);
            }
        });
        getActionMap().put("zoom-out", new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                zoomAt(-1, getWidth() / 2, getHeight() / 2);
            }
        });
    }

    private void hover(MouseEvent e) {
        int x = imageX(e.getX());
        int y = imageY(e.getY());
        if (x != hoverX || y != hoverY) {
            hoverX = x;
            hoverY = y;
            gestures.hover(x, y, true);
            repaint();
        }
    }

    private int imageX(int screenX) {
        return (int) Math.floor((screenX - originX) / zoom);
    }

    private int imageY(int screenY) {
        return (int) Math.floor((screenY - originY) / zoom);
    }

    void showImage(Pixels pixels) {
        boolean resized = image == null || pixels.width() != imageWidth || pixels.height() != imageHeight;
        if (resized) {
            image = new BufferedImage(pixels.width(), pixels.height(), BufferedImage.TYPE_INT_ARGB);
            imageWidth = pixels.width();
            imageHeight = pixels.height();
        }
        image.setRGB(0, 0, imageWidth, imageHeight, pixels.argb(), 0, imageWidth);
        if (resized) {
            fitted = false;
            fit();
        }
        repaint();
    }

    /** The color of pixel {@code (x, y)}, or empty outside the image. */
    OptionalInt colorAt(int x, int y) {
        if (image == null || x < 0 || y < 0 || x >= imageWidth || y >= imageHeight) {
            return OptionalInt.empty();
        }
        return OptionalInt.of(image.getRGB(x, y));
    }

    int imageWidth() {
        return imageWidth;
    }

    int imageHeight() {
        return imageHeight;
    }

    void showSelection(Selection selection) {
        outline = selection.isEmpty() ? null : outlineOf(selection);
        if (outline == null) {
            ants.stop();
        } else if (!ants.isRunning() && isShowing()) {
            ants.start();
        }
        repaint();
    }

    /** The edges between selected and unselected pixels. */
    private static Path2D outlineOf(Selection selection) {
        Path2D path = new Path2D.Float();
        Selection.Bounds b = selection.bounds().orElseThrow();
        for (int y = b.y(); y < b.y() + b.height(); y++) {
            for (int x = b.x(); x < b.x() + b.width(); x++) {
                if (!selection.contains(x, y)) {
                    continue;
                }
                if (!selection.contains(x, y - 1)) {
                    path.moveTo(x, y);
                    path.lineTo(x + 1, y);
                }
                if (!selection.contains(x, y + 1)) {
                    path.moveTo(x, y + 1);
                    path.lineTo(x + 1, y + 1);
                }
                if (!selection.contains(x - 1, y)) {
                    path.moveTo(x, y);
                    path.lineTo(x, y + 1);
                }
                if (!selection.contains(x + 1, y)) {
                    path.moveTo(x + 1, y);
                    path.lineTo(x + 1, y + 1);
                }
            }
        }
        return path;
    }

    void setBrush(int size, boolean outlined) {
        brushSize = size;
        brushOutline = outlined;
        repaint();
    }

    void setGrid(boolean show) {
        grid = show;
        repaint();
    }

    /** The sprite sheet's slices, drawn over the image with their names; the selected one stands out. */
    void showSlices(List<SliceRow> newSlices, int selected, int grid, boolean slicingTool) {
        slices = newSlices;
        selectedSlice = selected;
        tileSize = Math.max(1, grid);
        slicing = slicingTool;
        repaint();
    }

    void setSlicesShown(boolean show) {
        slicesShown = show;
        repaint();
    }

    void setTileGrid(boolean show) {
        tileGrid = show;
        repaint();
    }

    double zoom() {
        return zoom;
    }

    /** The image fills most of the canvas, centered, at the largest zoom level that fits. */
    void fit() {
        if (image == null || getWidth() <= 0 || getHeight() <= 0) {
            return;
        }
        double best = ZOOMS[0];
        for (double level : ZOOMS) {
            if (imageWidth * level <= getWidth() * 0.85 && imageHeight * level <= getHeight() * 0.85) {
                best = level;
            }
        }
        setZoom(best);
        fitted = true;
    }

    /** 100%, centered. */
    void actualSize() {
        setZoom(1);
    }

    private void setZoom(double level) {
        zoom = level;
        originX = Math.round((getWidth() - imageWidth * zoom) / 2);
        originY = Math.round((getHeight() - imageHeight * zoom) / 2);
        gestures.zoomed();
        repaint();
    }

    /** One zoom level in ({@code direction} 1) or out (-1), keeping the image point under {@code (x, y)} in place. */
    void zoomAt(int direction, int x, int y) {
        int index = 0;
        for (int i = 0; i < ZOOMS.length; i++) {
            if (ZOOMS[i] <= zoom) {
                index = i;
            }
        }
        int next = Math.clamp(index + direction, 0, ZOOMS.length - 1);
        if (ZOOMS[next] == zoom) {
            return;
        }
        double imageX = (x - originX) / zoom;
        double imageY = (y - originY) / zoom;
        zoom = ZOOMS[next];
        originX = Math.round(x - imageX * zoom);
        originY = Math.round(y - imageY * zoom);
        fitted = true;
        gestures.zoomed();
        repaint();
    }

    void setColors(Color newBackground, boolean dark) {
        background = newBackground;
        checkerLight = dark ? new Color(0x6B6B6B) : new Color(0xFFFFFF);
        checkerDark = dark ? new Color(0x555555) : new Color(0xD6D6D6);
        gridColor = dark ? new Color(255, 255, 255, 38) : new Color(0, 0, 0, 38);
        tileColor = dark ? new Color(255, 255, 255, 100) : new Color(0, 0, 0, 100);
        borderColor = dark ? new Color(0x5E6366) : new Color(0xB0B0B0);
        repaint();
    }

    @Override
    public void addNotify() {
        super.addNotify();
        if (outline != null) {
            ants.start();
        }
    }

    @Override
    public void removeNotify() {
        ants.stop();
        super.removeNotify();
    }

    void dispose() {
        ants.stop();
    }

    @Override
    protected void paintComponent(Graphics graphics) {
        Graphics2D g = (Graphics2D) graphics.create();
        try {
            g.setColor(background);
            g.fillRect(0, 0, getWidth(), getHeight());
            if (image == null) {
                return;
            }
            double width = imageWidth * zoom;
            double height = imageHeight * zoom;
            Rectangle2D area = new Rectangle2D.Double(originX, originY, width, height);
            // Two checks per pixel when zoomed in, so the checkerboard lines up with the pixel grid.
            int cell = zoom >= 8 ? (int) (zoom / 2) : 4;
            BufferedImage checker = new BufferedImage(cell * 2, cell * 2, BufferedImage.TYPE_INT_RGB);
            Graphics2D cg = checker.createGraphics();
            cg.setColor(checkerLight);
            cg.fillRect(0, 0, cell * 2, cell * 2);
            cg.setColor(checkerDark);
            cg.fillRect(cell, 0, cell, cell);
            cg.fillRect(0, cell, cell, cell);
            cg.dispose();
            g.setPaint(new TexturePaint(checker, new Rectangle2D.Double(originX, originY, cell * 2, cell * 2)));
            g.fill(area);

            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
            g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_SPEED);
            AffineTransform toScreen = new AffineTransform(zoom, 0, 0, zoom, originX, originY);
            g.drawImage(image, toScreen, null);

            Rectangle clip = g.getClipBounds() == null ? new Rectangle(0, 0, getWidth(), getHeight()) : g.getClipBounds();
            if (grid && zoom >= 6) {
                g.setColor(gridColor);
                drawGrid(g, 1, clip);
            }
            if ((tileGrid || slicing) && tileSize > 1 && tileSize * zoom >= 4) {
                g.setColor(tileColor);
                drawGrid(g, tileSize, clip);
            }
            g.setColor(borderColor);
            g.draw(new Rectangle2D.Double(originX - 0.5, originY - 0.5, width, height));

            if (brushOutline && hoverX != Integer.MIN_VALUE && !panning) {
                int offset = (brushSize - 1) / 2;
                double x = originX + (hoverX - offset) * zoom;
                double y = originY + (hoverY - offset) * zoom;
                double size = brushSize * zoom;
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_OFF);
                g.setColor(new Color(0, 0, 0, 160));
                g.draw(new Rectangle2D.Double(x - 1, y - 1, size + 1, size + 1));
                g.setColor(new Color(255, 255, 255, 200));
                g.draw(new Rectangle2D.Double(x, y, size - 1, size - 1));
            }

            paintSlices(g);

            if (outline != null) {
                Shape shape = toScreen.createTransformedShape(outline);
                g.setColor(Color.WHITE);
                g.setStroke(new BasicStroke(1f));
                g.draw(shape);
                g.setColor(Color.BLACK);
                g.setStroke(new BasicStroke(1f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER, 10, new float[]{4, 4},
                        antsPhase));
                g.draw(shape);
            }
        } finally {
            g.dispose();
        }
    }

    private void paintSlices(Graphics2D g) {
        if (slices.isEmpty() || !slicesShown) {
            return;
        }
        Color accent = UIManager.getColor("Component.focusColor");
        Color normal = accent != null ? accent : new Color(0x3592C4);
        Color chosen = new Color(0xE8A33D);
        Color problem = new Color(0xDB5C5C);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setFont(getFont().deriveFont(Font.PLAIN, 11f));
        FontMetrics metrics = g.getFontMetrics();
        for (int i = 0; i < slices.size(); i++) {
            SliceRow slice = slices.get(i);
            boolean selected = i == selectedSlice;
            double x = originX + slice.x() * zoom;
            double y = originY + slice.y() * zoom;
            double w = slice.width() * zoom;
            double h = slice.height() * zoom;
            Color color = selected ? chosen : slice.problem() ? problem : normal;
            if (selected) {
                g.setColor(new Color(color.getRed(), color.getGreen(), color.getBlue(), 40));
                g.fill(new Rectangle2D.Double(x, y, w, h));
            }
            g.setStroke(new BasicStroke(selected ? 2f : 1f));
            g.setColor(new Color(0, 0, 0, 120));
            g.draw(new Rectangle2D.Double(x + 1, y + 1, w - 1, h - 1));
            g.setColor(color);
            g.draw(new Rectangle2D.Double(x, y, w - 1, h - 1));
            String name = slice.name().isEmpty() ? "?" : slice.name();
            int textWidth = metrics.stringWidth(name);
            if (w >= 24 && h >= metrics.getHeight() + 2) {
                Shape clipBefore = g.getClip();
                g.clip(new Rectangle2D.Double(x, y, w, h));
                g.setColor(new Color(0, 0, 0, 150));
                g.fill(new Rectangle2D.Double(x + 1, y + 1, Math.min(textWidth + 6, w - 2), metrics.getHeight()));
                g.setColor(Color.WHITE);
                g.drawString(name, (float) (x + 4), (float) (y + 1 + metrics.getAscent()));
                g.setClip(clipBefore);
            }
        }
        g.setStroke(new BasicStroke(1f));
    }

    private void drawGrid(Graphics2D g, int step, Rectangle clip) {
        double width = imageWidth * zoom;
        double height = imageHeight * zoom;
        for (int x = step; x < imageWidth; x += step) {
            double sx = originX + x * zoom;
            if (sx >= clip.x - 1 && sx <= clip.x + clip.width + 1) {
                g.fill(new Rectangle2D.Double(sx, originY, 1, height));
            }
        }
        for (int y = step; y < imageHeight; y += step) {
            double sy = originY + y * zoom;
            if (sy >= clip.y - 1 && sy <= clip.y + clip.height + 1) {
                g.fill(new Rectangle2D.Double(originX, sy, width, 1));
            }
        }
    }
}
