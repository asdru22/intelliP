package com.asdrucorp.intellip.ui.structure;

import com.asdrucorp.intellip.presenter.StructureView;
import com.asdrucorp.intellip.presenter.Theme;
import com.asdrucorp.intellip.structure.Camera;
import com.asdrucorp.intellip.structure.Rasterizer;
import com.asdrucorp.intellip.structure.StructureScene;
import com.formdev.flatlaf.FlatClientProperties;

import javax.swing.AbstractButton;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JSlider;
import javax.swing.JToggleButton;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.MouseWheelEvent;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;

/**
 * The structure preview tab ({@link StructureView}): a tool bar (palette, layer cut, outline, reset view) above the
 * 3D picture, details and the hovered block below. Left drag turns the structure, right or middle drag (or Shift + left)
 * moves it, the wheel zooms at the mouse, double-click looks at it afresh. The picture is drawn by {@link Rasterizer} at
 * the screen's own pixel density.
 */
public final class StructurePanel extends JPanel implements StructureView {

    private static final String LOADING = "loading";
    private static final String MESSAGE = "message";
    private static final String STRUCTURE = "structure";

    private final CardLayout cards = new CardLayout();
    private final JPanel content = new JPanel(cards);
    private final JLabel loading = new JLabel("", SwingConstants.CENTER);
    private final JLabel message = new JLabel("", SwingConstants.CENTER);
    private final Canvas canvas = new Canvas();
    private final JLabel details = new JLabel(" ");
    private final JLabel hovered = new JLabel(" ");
    private final JLabel paletteLabel = new JLabel("Palette ");
    private final JComboBox<String> palettes = new JComboBox<>();
    private final JLabel layerLabel = new JLabel();
    private final JSlider layers = new JSlider(0, 0, 0);
    private final JToggleButton outline = toolButton(new JToggleButton("Outline", true), "Show the structure's bounds");
    private final JButton reset = toolButton(new JButton("Reset View"), "Look at the whole structure again (double-click)");
    private final JButton copyFromWorld = toolButton(new JButton("Copy from World"), null);
    private Listener listener = new Listener() {
        @Override
        public void onPaletteChanged(int palette) {
        }

        @Override
        public void onLayerChanged(int maxY) {
        }

        @Override
        public void onBlockHovered(int block) {
        }

        @Override
        public void onCopyFromWorldRequested() {
        }
    };
    /** Set while the view itself moves a control, so it is not reported back. */
    private boolean updating;

    public StructurePanel() {
        super(new BorderLayout());
        add(toolBar(), BorderLayout.NORTH);
        Color dim = UIManager.getColor("Label.disabledForeground");
        loading.setForeground(dim);
        message.setForeground(dim);
        content.add(loading, LOADING);
        content.add(message, MESSAGE);
        JPanel structure = new JPanel(new BorderLayout());
        structure.setOpaque(false);
        structure.add(canvas, BorderLayout.CENTER);
        JPanel footer = new JPanel();
        footer.setLayout(new BoxLayout(footer, BoxLayout.Y_AXIS));
        footer.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(1, 0, 0, 0, UIManager.getColor("Component.borderColor")),
                BorderFactory.createEmptyBorder(4, 8, 4, 8)));
        details.setForeground(dim);
        footer.add(hovered);
        footer.add(details);
        structure.add(footer, BorderLayout.SOUTH);
        content.add(structure, STRUCTURE);
        add(content, BorderLayout.CENTER);

        palettes.addActionListener(_ -> {
            if (!updating && palettes.getSelectedIndex() >= 0) {
                listener.onPaletteChanged(palettes.getSelectedIndex());
            }
        });
        layers.addChangeListener(_ -> {
            showLayer();
            if (!updating && !layers.getValueIsAdjusting()) {
                listener.onLayerChanged(layers.getValue());
            }
        });
        outline.addActionListener(_ -> canvas.redraw());
        reset.addActionListener(_ -> canvas.resetCamera());
        copyFromWorld.addActionListener(_ -> listener.onCopyFromWorldRequested());
        copyFromWorld.setVisible(false);
        setPalettes(1, 0);
        setLayers(1, 0);
        showLoading("");
    }

    private JComponent toolBar() {
        JPanel bar = new JPanel();
        bar.setLayout(new BoxLayout(bar, BoxLayout.X_AXIS));
        bar.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, 1, 0, UIManager.getColor("Component.borderColor")),
                BorderFactory.createEmptyBorder(2, 8, 2, 8)));
        bar.add(paletteLabel);
        palettes.setFocusable(false);
        palettes.setMaximumSize(new Dimension(140, palettes.getPreferredSize().height));
        bar.add(palettes);
        bar.add(Box.createHorizontalStrut(12));
        bar.add(layerLabel);
        bar.add(Box.createHorizontalStrut(4));
        layers.setFocusable(false);
        layers.setToolTipText("Hide the layers above this height, to look inside");
        Dimension size = new Dimension(180, layers.getPreferredSize().height);
        layers.setPreferredSize(size);
        layers.setMaximumSize(size);
        bar.add(layers);
        bar.add(Box.createHorizontalGlue());
        bar.add(copyFromWorld);
        bar.add(outline);
        bar.add(reset);
        return bar;
    }

    private static <B extends AbstractButton> B toolButton(B button, String tooltip) {
        button.putClientProperty(FlatClientProperties.BUTTON_TYPE, FlatClientProperties.BUTTON_TYPE_TOOLBAR_BUTTON);
        button.setFocusable(false);
        button.setToolTipText(tooltip);
        return button;
    }

    private void showLayer() {
        layerLabel.setText(layers.getValue() == layers.getMaximum() ? "All layers"
                : "Layers 0 – " + layers.getValue());
    }

    @Override
    public void setListener(Listener listener) {
        this.listener = listener;
    }

    @Override
    public void setWorldCopy(String description, boolean enabled) {
        copyFromWorld.setVisible(description != null);
        copyFromWorld.setToolTipText(description);
        copyFromWorld.setEnabled(enabled);
    }

    @Override
    public void showLoading(String text) {
        loading.setText(text);
        cards.show(content, LOADING);
    }

    @Override
    public void showError(String text) {
        message.setText(text);
        cards.show(content, MESSAGE);
    }

    @Override
    public void showStructure(StructureScene scene, boolean resetCamera) {
        canvas.show(scene, resetCamera);
        cards.show(content, STRUCTURE);
    }

    @Override
    public void setPalettes(int count, int selected) {
        updating = true;
        try {
            palettes.removeAllItems();
            for (int i = 0; i < count; i++) {
                palettes.addItem(String.valueOf(i + 1));
            }
            if (selected >= 0 && selected < count) {
                palettes.setSelectedIndex(selected);
            }
        } finally {
            updating = false;
        }
        palettes.setVisible(count > 1);
        paletteLabel.setVisible(count > 1);
    }

    @Override
    public void setLayers(int height, int maxY) {
        updating = true;
        try {
            layers.setMaximum(Math.max(0, height - 1));
            layers.setValue(maxY);
        } finally {
            updating = false;
        }
        layers.setEnabled(height > 1);
        showLayer();
    }

    @Override
    public void showDetails(String text) {
        details.setText(text.isEmpty() ? " " : text);
    }

    @Override
    public void showHovered(String text) {
        hovered.setText(text.isEmpty() ? " " : text);
    }

    @Override
    public void applyTheme(Theme theme) {
        canvas.light = theme == Theme.INTELLIJ;
        canvas.redraw();
    }

    /** The 3D picture: owns the camera, draws through a {@link Rasterizer} sized to the screen's pixels. */
    private final class Canvas extends JComponent {
        private StructureScene scene = StructureScene.EMPTY;
        private Camera camera;
        private Rasterizer rasterizer;
        private BufferedImage image;
        private boolean dirty = true;
        private boolean light;
        private int hoveredBlock = -1;
        /** Device pixels per component pixel, of the last paint. */
        private double density = 1;

        Canvas() {
            setOpaque(true);
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            MouseAdapter mouse = new MouseAdapter() {
                private int lastX;
                private int lastY;

                @Override
                public void mousePressed(MouseEvent e) {
                    lastX = e.getX();
                    lastY = e.getY();
                }

                @Override
                public void mouseDragged(MouseEvent e) {
                    if (camera == null) {
                        return;
                    }
                    int dx = e.getX() - lastX;
                    int dy = e.getY() - lastY;
                    lastX = e.getX();
                    lastY = e.getY();
                    boolean pan = SwingUtilities.isRightMouseButton(e) || SwingUtilities.isMiddleMouseButton(e)
                            || e.isShiftDown();
                    if (pan) {
                        camera = camera.withPan(camera.panX() + dx * density, camera.panY() + dy * density);
                    } else {
                        camera = camera.withAngles(camera.yaw() + dx * 0.01, camera.pitch() + dy * 0.01);
                    }
                    redraw();
                }

                @Override
                public void mouseMoved(MouseEvent e) {
                    hover(e.getX(), e.getY());
                }

                @Override
                public void mouseExited(MouseEvent e) {
                    hover(-1, -1);
                }

                @Override
                public void mouseClicked(MouseEvent e) {
                    if (e.getClickCount() == 2 && SwingUtilities.isLeftMouseButton(e)) {
                        resetCamera();
                    }
                }

                @Override
                public void mouseWheelMoved(MouseWheelEvent e) {
                    if (camera == null) {
                        return;
                    }
                    double factor = Math.pow(1.15, -e.getPreciseWheelRotation());
                    double scale = Math.clamp(camera.scale() * factor, 0.05, 2000);
                    factor = scale / camera.scale();
                    // keep the point under the mouse where it is
                    double mx = e.getX() * density - pixelWidth() / 2.0;
                    double my = e.getY() * density - pixelHeight() / 2.0;
                    camera = camera.withScale(scale).withPan(mx - (mx - camera.panX()) * factor,
                            my - (my - camera.panY()) * factor);
                    redraw();
                }
            };
            addMouseListener(mouse);
            addMouseMotionListener(mouse);
            addMouseWheelListener(mouse);
        }

        void show(StructureScene newScene, boolean resetCamera) {
            scene = newScene;
            if (resetCamera) {
                camera = null;
            }
            redraw();
        }

        void resetCamera() {
            camera = null;
            redraw();
        }

        void redraw() {
            dirty = true;
            repaint();
        }

        private int pixelWidth() {
            return Math.max(1, (int) Math.ceil(getWidth() * density));
        }

        private int pixelHeight() {
            return Math.max(1, (int) Math.ceil(getHeight() * density));
        }

        private void hover(int x, int y) {
            int block = rasterizer == null || x < 0 ? -1
                    : rasterizer.blockAt((int) (x * density), (int) (y * density));
            if (block != hoveredBlock) {
                hoveredBlock = block;
                listener.onBlockHovered(block);
            }
        }

        @Override
        protected void paintComponent(Graphics graphics) {
            Graphics2D g = (Graphics2D) graphics.create();
            try {
                double scale = g.getTransform().getScaleX();
                if (scale != density) {
                    density = scale;
                    dirty = true;
                }
                int width = pixelWidth();
                int height = pixelHeight();
                if (rasterizer == null || rasterizer.width() != width || rasterizer.height() != height) {
                    rasterizer = new Rasterizer(width, height);
                    image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
                    dirty = true;
                }
                if (camera == null) {
                    camera = Camera.looking(scene.size(), width, height);
                    dirty = true;
                }
                if (dirty) {
                    dirty = false;
                    int background = light ? 0xFFE8EBF0 : 0xFF1E1F22;
                    int lines = outline.isSelected() ? (light ? 0x90404040 : 0x90C0C0C0) : 0;
                    rasterizer.render(scene, camera, background, lines);
                    int[] target = ((DataBufferInt) image.getRaster().getDataBuffer()).getData();
                    System.arraycopy(rasterizer.pixels(), 0, target, 0, target.length);
                }
                g.drawImage(image, 0, 0, getWidth(), getHeight(), null);
            } finally {
                g.dispose();
            }
        }
    }
}
