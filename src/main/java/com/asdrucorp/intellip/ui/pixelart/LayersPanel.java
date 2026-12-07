package com.asdrucorp.intellip.ui.pixelart;

import com.asdrucorp.intellip.presenter.PixelEditorView.LayerRow;
import com.formdev.flatlaf.FlatClientProperties;

import javax.swing.BorderFactory;
import javax.swing.Icon;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSlider;
import javax.swing.Scrollable;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.List;

/**
 * The layers, topmost first like every paint program lists them (the presenter counts bottom first). Click a row to
 * make it active, click the eye to hide or show it, double-click to rename, drag to reorder; the slider sets the active
 * layer's opacity.
 */
final class LayersPanel extends JPanel {

    interface Listener {
        void selected(int index);

        void added();

        void deleted();

        void duplicated();

        void mergedDown();

        void renamed(int index, String name);

        void visibilityChanged(int index, boolean visible);

        void opacityChanged(int index, int opacity, boolean committed);

        void moved(int from, int to);
    }

    private final Listener listener;
    private final Rows rows = new Rows();
    private final JScrollPane scroll = new JScrollPane(rows);
    private final JSlider opacity = new JSlider(0, 100, 100);
    private final JLabel opacityValue = new JLabel("100%");
    private final JButton delete;
    private final JButton merge;
    private final JButton up;
    private final JButton down;
    private boolean updating;

    LayersPanel(Listener listener) {
        super(new BorderLayout(0, 4));
        this.listener = listener;
        setOpaque(false);
        JLabel title = new JLabel("Layers");
        title.putClientProperty(FlatClientProperties.STYLE_CLASS, "h4");
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 0, 0));
        buttons.setOpaque(false);
        buttons.add(button(PixelArtIcons.add(), "New layer", listener::added));
        buttons.add(button(PixelArtIcons.duplicate(), "Duplicate layer", listener::duplicated));
        merge = button(PixelArtIcons.mergeDown(), "Merge down", listener::mergedDown);
        buttons.add(merge);
        up = button(PixelArtIcons.up(), "Move up", () -> moveActive(1));
        buttons.add(up);
        down = button(PixelArtIcons.down(), "Move down", () -> moveActive(-1));
        buttons.add(down);
        delete = button(PixelArtIcons.remove(), "Delete layer", listener::deleted);
        buttons.add(delete);
        JPanel header = new JPanel(new BorderLayout());
        header.setOpaque(false);
        header.add(title, BorderLayout.WEST);
        header.add(buttons, BorderLayout.EAST);
        add(header, BorderLayout.NORTH);

        // One row at least: the list scrolls when the side column is short of room.
        scroll.setMinimumSize(new Dimension(0, Rows.HEIGHT + 2));
        scroll.setBorder(BorderFactory.createLineBorder(borderColor()));
        add(scroll, BorderLayout.CENTER);

        JPanel opacityRow = new JPanel(new BorderLayout(6, 0));
        opacityRow.setOpaque(false);
        opacityRow.add(new JLabel("Opacity"), BorderLayout.WEST);
        opacity.setFocusable(false);
        opacity.addChangeListener(_ -> {
            opacityValue.setText(opacity.getValue() + "%");
            if (!updating && rows.active >= 0) {
                listener.opacityChanged(rows.active, (int) Math.round(opacity.getValue() * 2.55),
                        !opacity.getValueIsAdjusting());
            }
        });
        opacityValue.setPreferredSize(new Dimension(36, opacityValue.getPreferredSize().height));
        opacityRow.add(opacity, BorderLayout.CENTER);
        opacityRow.add(opacityValue, BorderLayout.EAST);
        add(opacityRow, BorderLayout.SOUTH);
    }

    private static Color borderColor() {
        Color border = UIManager.getColor("Component.borderColor");
        return border != null ? border : Color.GRAY;
    }

    private static JButton button(Icon icon, String tooltip, Runnable action) {
        JButton button = new JButton(icon);
        button.setToolTipText(tooltip);
        button.putClientProperty(FlatClientProperties.BUTTON_TYPE, FlatClientProperties.BUTTON_TYPE_TOOLBAR_BUTTON);
        button.setFocusable(false);
        button.addActionListener(_ -> action.run());
        return button;
    }

    private void moveActive(int delta) {
        int target = rows.active + delta;
        if (rows.active >= 0 && target >= 0 && target < rows.layers.size()) {
            listener.moved(rows.active, target);
        }
    }

    void showLayers(List<LayerRow> layers, int active) {
        rows.layers = layers;
        rows.active = active;
        delete.setEnabled(layers.size() > 1);
        merge.setEnabled(active > 0);
        up.setEnabled(active < layers.size() - 1);
        down.setEnabled(active > 0);
        updating = true;
        try {
            if (!opacity.getValueIsAdjusting() && active >= 0 && active < layers.size()) {
                opacity.setValue((int) Math.round(layers.get(active).opacity() / 2.55));
            }
        } finally {
            updating = false;
        }
        boolean resized = rows.getPreferredScrollableViewportSize().height != scroll.getViewport().getHeight();
        rows.revalidate();
        rows.repaint();
        if (resized) {
            // The list is as tall as its rows: the side column lays out again.
            scroll.invalidate();
            revalidate();
        }
    }

    /** The rows, painted; row 0 on screen is the top layer. */
    private final class Rows extends JComponent implements Scrollable {
        private static final int HEIGHT = 26;
        private static final int EYE = 26;
        /** Rows shown before the list scrolls. */
        private static final int MAX_ROWS = 8;
        List<LayerRow> layers = List.of();
        int active = -1;
        private int pressed = -1;
        private int dropAt = -1;

        Rows() {
            MouseAdapter mouse = new MouseAdapter() {
                @Override
                public void mousePressed(MouseEvent e) {
                    int layer = layerAt(e.getY());
                    if (layer < 0 || !SwingUtilities.isLeftMouseButton(e)) {
                        return;
                    }
                    if (e.getX() < EYE) {
                        listener.visibilityChanged(layer, !layers.get(layer).visible());
                        return;
                    }
                    if (e.getClickCount() == 2) {
                        rename(layer);
                        return;
                    }
                    pressed = layer;
                    if (layer != active) {
                        listener.selected(layer);
                    }
                }

                @Override
                public void mouseDragged(MouseEvent e) {
                    if (pressed < 0) {
                        return;
                    }
                    int row = Math.clamp(Math.round(e.getY() / (float) HEIGHT), 0, layers.size());
                    if (row != dropAt) {
                        dropAt = row;
                        repaint();
                    }
                }

                @Override
                public void mouseReleased(MouseEvent e) {
                    int from = pressed;
                    int row = dropAt;
                    pressed = -1;
                    dropAt = -1;
                    repaint();
                    if (from < 0 || row < 0) {
                        return;
                    }
                    // Screen row r sits above layer (size - 1 - r); dropping there puts the layer at that index.
                    int fromRow = layers.size() - 1 - from;
                    if (row == fromRow || row == fromRow + 1) {
                        return;
                    }
                    int targetRow = row > fromRow ? row - 1 : row;
                    listener.moved(from, layers.size() - 1 - targetRow);
                }
            };
            addMouseListener(mouse);
            addMouseMotionListener(mouse);
        }

        private void rename(int layer) {
            Object name = JOptionPane.showInputDialog(SwingUtilities.getWindowAncestor(this), "Layer name:",
                    "Rename Layer", JOptionPane.PLAIN_MESSAGE, null, null, layers.get(layer).name());
            if (name != null) {
                listener.renamed(layer, name.toString());
            }
        }

        private int layerAt(int y) {
            int row = y / HEIGHT;
            return row < 0 || row >= layers.size() ? -1 : layers.size() - 1 - row;
        }

        @Override
        public Dimension getPreferredSize() {
            return new Dimension(180, Math.max(1, layers.size()) * HEIGHT);
        }

        @Override
        protected void paintComponent(Graphics graphics) {
            Graphics2D g = (Graphics2D) graphics.create();
            try {
                g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
                Color selection = UIManager.getColor("List.selectionBackground");
                Color selectionText = UIManager.getColor("List.selectionForeground");
                Color text = UIManager.getColor("List.foreground");
                Color dim = UIManager.getColor("Label.disabledForeground");
                Color background = UIManager.getColor("List.background");
                g.setColor(background != null ? background : getBackground());
                g.fillRect(0, 0, getWidth(), getHeight());
                FontMetrics metrics = g.getFontMetrics();
                for (int row = 0; row < layers.size(); row++) {
                    int layer = layers.size() - 1 - row;
                    LayerRow info = layers.get(layer);
                    int y = row * HEIGHT;
                    boolean isActive = layer == active;
                    if (isActive && selection != null) {
                        g.setColor(selection);
                        g.fillRect(0, y, getWidth(), HEIGHT);
                    }
                    PixelArtIcons.eye(info.visible()).paintIcon(this, g, 5, y + (HEIGHT - 16) / 2);
                    g.setColor(isActive && selectionText != null ? selectionText : text);
                    int baseline = y + (HEIGHT + metrics.getAscent() - metrics.getDescent()) / 2;
                    g.drawString(info.name(), EYE + 4, baseline);
                    if (info.opacity() < 255) {
                        String percent = Math.round(info.opacity() / 2.55) + "%";
                        g.setColor(dim != null ? dim : Color.GRAY);
                        g.drawString(percent, getWidth() - metrics.stringWidth(percent) - 6, baseline);
                    }
                }
                if (dropAt >= 0) {
                    Color accent = UIManager.getColor("Component.focusColor");
                    g.setColor(accent != null ? accent : Color.CYAN);
                    g.fillRect(0, Math.max(0, dropAt * HEIGHT - 1), getWidth(), 2);
                }
            } finally {
                g.dispose();
            }
        }

        @Override
        public Dimension getPreferredScrollableViewportSize() {
            return new Dimension(180, HEIGHT * Math.clamp(layers.size(), 1, MAX_ROWS));
        }

        @Override
        public int getScrollableUnitIncrement(Rectangle visible, int orientation, int direction) {
            return HEIGHT;
        }

        @Override
        public int getScrollableBlockIncrement(Rectangle visible, int orientation, int direction) {
            return visible.height;
        }

        @Override
        public boolean getScrollableTracksViewportWidth() {
            return true;
        }

        @Override
        public boolean getScrollableTracksViewportHeight() {
            return getParent() != null && getParent().getHeight() > getPreferredSize().height;
        }
    }
}
