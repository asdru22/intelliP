package com.asdrucorp.intellip.ui.pixelart;

import com.asdrucorp.intellip.pixelart.Colors;
import com.asdrucorp.intellip.presenter.PixelEditorView.Button;
import com.asdrucorp.intellip.presenter.PixelEditorView.ColorState;
import com.formdev.flatlaf.FlatClientProperties;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JSpinner;
import javax.swing.JTabbedPane;
import javax.swing.JTextField;
import javax.swing.SpinnerNumberModel;
import javax.swing.UIManager;
import java.awt.BasicStroke;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.OptionalInt;
import java.util.function.DoubleToIntFunction;
import java.util.function.IntConsumer;

/**
 * Finds the perfect color: the primary and secondary swatches, a color wheel, RGB / HSV / HSL sliders whose tracks show
 * where each value leads, an alpha slider, a hex field and a strip of hue-shifted shades. It edits the target swatch
 * and reports every change; dragging reports as it goes and commits on release.
 */
final class ColorPanel extends JPanel {

    interface Listener {
        void edited(int argb, boolean committed);

        void targetSelected(Button target);

        void swapped();
    }

    private static final int SHADE_STEPS = 3;

    private final Listener listener;
    private final SwatchPair swatches = new SwatchPair();
    private final ColorWheel wheel;
    private final List<Row> rows = new ArrayList<>();
    private final JTextField hex = new JTextField(9);
    private final ShadeStrip shades = new ShadeStrip();

    /** The color being edited, kept as HSV so the hue survives grays. */
    private double hue;
    private double saturation;
    private double value;
    private int alpha = 255;
    private int argb = 0xFF000000;
    /** The color last reported, so the echo coming back does not reset the hue. */
    private Integer reported;
    private boolean updating;

    /** One slider with its number field. */
    private static final class Row {
        final GradientSlider slider;
        final JSpinner spinner;
        final java.util.function.IntSupplier read;

        Row(GradientSlider slider, JSpinner spinner, java.util.function.IntSupplier read) {
            this.slider = slider;
            this.spinner = spinner;
            this.read = read;
        }

        void refresh() {
            int current = read.getAsInt();
            slider.setValue(current);
            spinner.setValue(current);
            slider.repaint();
        }
    }

    ColorPanel(Listener listener) {
        super(new GridBagLayout());
        this.listener = listener;
        setOpaque(false);
        wheel = new ColorWheel((h, s, v, adjusting) -> {
            hue = h;
            saturation = s;
            value = v;
            argb = Colors.fromHsv(new Colors.Hsv(hue, saturation, value), alpha);
            emit(!adjusting);
        });

        JPanel top = new JPanel(new BorderLayout(6, 0));
        top.setOpaque(false);
        JPanel swatchColumn = new JPanel(new BorderLayout(0, 4));
        swatchColumn.setOpaque(false);
        swatchColumn.add(swatches, BorderLayout.NORTH);
        JButton swap = new JButton(PixelArtIcons.swap());
        swap.setToolTipText("Swap colors (X)");
        swap.putClientProperty(FlatClientProperties.BUTTON_TYPE, FlatClientProperties.BUTTON_TYPE_TOOLBAR_BUTTON);
        swap.setFocusable(false);
        swap.addActionListener(_ -> listener.swapped());
        JPanel swapRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        swapRow.setOpaque(false);
        swapRow.add(swap);
        swatchColumn.add(swapRow, BorderLayout.CENTER);
        top.add(swatchColumn, BorderLayout.WEST);
        top.add(wheel, BorderLayout.CENTER);

        JTabbedPane models = new JTabbedPane();
        models.putClientProperty(FlatClientProperties.TABBED_PANE_TAB_TYPE, FlatClientProperties.TABBED_PANE_TAB_TYPE_UNDERLINED);
        models.putClientProperty("JTabbedPane.tabHeight", 24);
        models.setFocusable(false);
        models.addTab("RGB", modelPanel(
                row("R", 255, () -> Colors.red(argb), v -> setRgb(v, Colors.green(argb), Colors.blue(argb)),
                        t -> Colors.argb(255, (int) Math.round(t * 255), Colors.green(argb), Colors.blue(argb))),
                row("G", 255, () -> Colors.green(argb), v -> setRgb(Colors.red(argb), v, Colors.blue(argb)),
                        t -> Colors.argb(255, Colors.red(argb), (int) Math.round(t * 255), Colors.blue(argb))),
                row("B", 255, () -> Colors.blue(argb), v -> setRgb(Colors.red(argb), Colors.green(argb), v),
                        t -> Colors.argb(255, Colors.red(argb), Colors.green(argb), (int) Math.round(t * 255)))));
        models.addTab("HSV", modelPanel(
                row("H", 360, () -> (int) Math.round(hue) % 360, v -> setHsv(v, saturation, value),
                        t -> Colors.fromHsv(new Colors.Hsv(t * 360, 1, 1), 255)),
                row("S", 100, () -> (int) Math.round(saturation * 100), v -> setHsv(hue, v / 100.0, value),
                        t -> Colors.fromHsv(new Colors.Hsv(hue, t, value), 255)),
                row("V", 100, () -> (int) Math.round(value * 100), v -> setHsv(hue, saturation, v / 100.0),
                        t -> Colors.fromHsv(new Colors.Hsv(hue, saturation, t), 255))));
        models.addTab("HSL", modelPanel(
                row("H", 360, () -> (int) Math.round(hue) % 360, v -> setHsl(v, hsl().saturation(), hsl().lightness()),
                        t -> Colors.fromHsl(new Colors.Hsl(t * 360, 1, 0.5), 255)),
                row("S", 100, () -> (int) Math.round(hsl().saturation() * 100),
                        v -> setHsl(hue, v / 100.0, hsl().lightness()),
                        t -> Colors.fromHsl(new Colors.Hsl(hue, t, hsl().lightness()), 255)),
                row("L", 100, () -> (int) Math.round(hsl().lightness() * 100),
                        v -> setHsl(hue, hsl().saturation(), v / 100.0),
                        t -> Colors.fromHsl(new Colors.Hsl(hue, hsl().saturation(), t), 255))));

        JPanel alphaPanel = modelPanel(row("A", 255, () -> alpha, v -> {
            alpha = v;
            argb = Colors.withAlpha(argb, v);
        }, t -> Colors.withAlpha(argb, (int) Math.round(t * 255))));

        JPanel hexRow = new JPanel(new BorderLayout(6, 0));
        hexRow.setOpaque(false);
        hexRow.add(new JLabel("Hex"), BorderLayout.WEST);
        hex.setToolTipText("#RRGGBB or #AARRGGBB");
        hex.addActionListener(_ -> readHex());
        hex.addFocusListener(new FocusAdapter() {
            @Override
            public void focusLost(FocusEvent e) {
                readHex();
            }
        });
        hexRow.add(hex, BorderLayout.CENTER);

        JLabel shadesLabel = new JLabel("Shades");
        shadesLabel.setToolTipText("Darker shades lean toward blue, lighter ones toward yellow");

        GridBagConstraints c = new GridBagConstraints();
        c.gridx = 0;
        c.fill = GridBagConstraints.HORIZONTAL;
        c.weightx = 1;
        c.insets = new Insets(0, 0, 6, 0);
        add(top, c);
        add(models, c);
        c.insets = new Insets(0, 0, 4, 0);
        add(alphaPanel, c);
        add(hexRow, c);
        c.insets = new Insets(2, 0, 2, 0);
        add(shadesLabel, c);
        add(shades, c);
        refresh();
    }

    private Colors.Hsl hsl() {
        Colors.Hsl hsl = Colors.toHsl(argb);
        return new Colors.Hsl(hue, hsl.saturation(), hsl.lightness());
    }

    private Row row(String label, int max, java.util.function.IntSupplier read, IntConsumer write,
                    DoubleToIntFunction track) {
        SpinnerNumberModel model = new SpinnerNumberModel(0, 0, max, 1);
        JSpinner spinner = new JSpinner(model);
        spinner.putClientProperty("JComponent.minimumWidth", 0);
        JSpinner.NumberEditor editor = new JSpinner.NumberEditor(spinner, "#");
        editor.getTextField().setColumns(3);
        spinner.setEditor(editor);
        GradientSlider slider = new GradientSlider(max, track, (v, adjusting) -> {
            write.accept(v);
            emit(!adjusting);
        });
        spinner.addChangeListener(_ -> {
            if (!updating) {
                write.accept((Integer) spinner.getValue());
                emit(true);
            }
        });
        Row row = new Row(slider, spinner, read);
        rows.add(row);
        JLabel name = new JLabel(label);
        name.setPreferredSize(new Dimension(12, name.getPreferredSize().height));
        slider.putClientProperty("row-label", name);
        return row;
    }

    private static JPanel modelPanel(Row... rows) {
        JPanel panel = new JPanel(new GridBagLayout());
        panel.setOpaque(false);
        panel.setBorder(BorderFactory.createEmptyBorder(4, 0, 0, 0));
        GridBagConstraints c = new GridBagConstraints();
        c.gridy = 0;
        c.insets = new Insets(1, 0, 1, 4);
        for (Row row : rows) {
            c.gridx = 0;
            c.weightx = 0;
            c.fill = GridBagConstraints.NONE;
            panel.add((JComponent) row.slider.getClientProperty("row-label"), c);
            c.gridx = 1;
            c.weightx = 1;
            c.fill = GridBagConstraints.HORIZONTAL;
            panel.add(row.slider, c);
            c.gridx = 2;
            c.weightx = 0;
            c.fill = GridBagConstraints.NONE;
            panel.add(row.spinner, c);
            c.gridy++;
        }
        return panel;
    }

    private void setRgb(int r, int g, int b) {
        argb = Colors.argb(alpha, r, g, b);
        takeHsvOf(argb);
    }

    private void setHsv(double h, double s, double v) {
        hue = Colors.normalizeHue(h);
        saturation = s;
        value = v;
        argb = Colors.fromHsv(new Colors.Hsv(hue, saturation, value), alpha);
    }

    private void setHsl(double h, double s, double l) {
        hue = Colors.normalizeHue(h);
        argb = Colors.fromHsl(new Colors.Hsl(hue, s, l), alpha);
        Colors.Hsv hsv = Colors.toHsv(argb);
        saturation = hsv.saturation();
        value = hsv.value();
    }

    /** Takes saturation and value of {@code color}, and its hue unless it is gray (where hue means nothing). */
    private void takeHsvOf(int color) {
        Colors.Hsv hsv = Colors.toHsv(color);
        if (hsv.saturation() > 0 && hsv.value() > 0) {
            hue = hsv.hue();
        }
        saturation = hsv.saturation();
        value = hsv.value();
    }

    private void readHex() {
        if (updating) {
            return;
        }
        OptionalInt parsed = Colors.parseHex(hex.getText());
        if (parsed.isEmpty()) {
            hex.setText(Colors.hex(argb));
            return;
        }
        if (parsed.getAsInt() == argb) {
            return;
        }
        argb = parsed.getAsInt();
        alpha = Colors.alpha(argb);
        takeHsvOf(argb);
        emit(true);
    }

    private void emit(boolean committed) {
        refresh();
        reported = argb;
        listener.edited(argb, committed);
    }

    /** Shows the colors; the target's color goes into the editors unless it is the color they just reported. */
    void show(ColorState state) {
        swatches.show(state);
        int target = state.target() == Button.PRIMARY ? state.primary() : state.secondary();
        if (reported == null || target != reported) {
            argb = target;
            alpha = Colors.alpha(target);
            takeHsvOf(target);
            reported = null;
            refresh();
        }
    }

    private void refresh() {
        updating = true;
        try {
            wheel.setHsv(hue, saturation, value);
            rows.forEach(Row::refresh);
            if (!hex.isFocusOwner() || !hex.getText().equalsIgnoreCase(Colors.hex(argb))) {
                hex.setText(Colors.hex(argb));
            }
            shades.show(Colors.shades(Colors.withAlpha(argb, 255), SHADE_STEPS));
        } finally {
            updating = false;
        }
    }

    /** Fills a checkerboard, so transparent colors show as such. */
    static void paintChecker(Graphics2D g, int x, int y, int width, int height, int cell) {
        Graphics2D c = (Graphics2D) g.create();
        try {
            c.clipRect(x, y, width, height);
            c.setColor(new Color(0xFFFFFF));
            c.fillRect(x, y, width, height);
            c.setColor(new Color(0xCCCCCC));
            for (int cy = 0; cy * cell < height; cy++) {
                for (int cx = 0; cx * cell < width; cx++) {
                    if ((cx + cy) % 2 == 1) {
                        c.fillRect(x + cx * cell, y + cy * cell, cell, cell);
                    }
                }
            }
        } finally {
            c.dispose();
        }
    }

    /** The primary color over the secondary one, like paint programs show them; click one to edit it. */
    private final class SwatchPair extends JComponent {
        private static final int SIZE = 30;
        private static final int OFFSET = 14;
        private ColorState state = new ColorState(0xFF000000, 0, Button.PRIMARY, -1);

        SwatchPair() {
            setPreferredSize(new Dimension(SIZE + OFFSET + 2, SIZE + OFFSET + 2));
            setToolTipText("Click to edit the primary (left button) or secondary (right button) color");
            addMouseListener(new MouseAdapter() {
                @Override
                public void mousePressed(MouseEvent e) {
                    listener.targetSelected(primaryBounds().contains(e.getPoint()) ? Button.PRIMARY : Button.SECONDARY);
                }
            });
        }

        private Rectangle primaryBounds() {
            return new Rectangle(1, 1, SIZE, SIZE);
        }

        void show(ColorState newState) {
            state = newState;
            repaint();
        }

        @Override
        protected void paintComponent(Graphics graphics) {
            Graphics2D g = (Graphics2D) graphics.create();
            try {
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                swatch(g, 1 + OFFSET, 1 + OFFSET, state.secondary(), state.target() == Button.SECONDARY);
                swatch(g, 1, 1, state.primary(), state.target() == Button.PRIMARY);
            } finally {
                g.dispose();
            }
        }

        private void swatch(Graphics2D g, int x, int y, int color, boolean target) {
            paintChecker(g, x, y, SIZE, SIZE, 5);
            g.setColor(new Color(color, true));
            g.fillRect(x, y, SIZE, SIZE);
            Color accent = UIManager.getColor("Component.focusColor");
            g.setStroke(new BasicStroke(target ? 2f : 1f));
            g.setColor(target ? (accent != null ? accent : new Color(0x3592C4)) : Color.GRAY);
            g.drawRect(x, y, SIZE - 1, SIZE - 1);
        }
    }

    /** Hue-shifted shades of the color, dark to light; click one to take it. */
    private final class ShadeStrip extends JComponent {
        private List<Integer> colors = List.of();

        ShadeStrip() {
            setPreferredSize(new Dimension(150, 20));
            setMinimumSize(new Dimension(40, 20));
            setToolTipText("Click a shade to take it");
            addMouseListener(new MouseAdapter() {
                @Override
                public void mousePressed(MouseEvent e) {
                    if (colors.isEmpty()) {
                        return;
                    }
                    int index = Math.clamp((long) e.getX() * colors.size() / Math.max(1, getWidth()), 0, colors.size() - 1);
                    int picked = Colors.withAlpha(colors.get(index), alpha);
                    argb = picked;
                    takeHsvOf(picked);
                    emit(true);
                }
            });
        }

        void show(List<Integer> newColors) {
            colors = newColors;
            repaint();
        }

        @Override
        protected void paintComponent(Graphics graphics) {
            Graphics2D g = (Graphics2D) graphics.create();
            try {
                int n = colors.size();
                for (int i = 0; i < n; i++) {
                    int x0 = i * getWidth() / n;
                    int x1 = (i + 1) * getWidth() / n;
                    g.setColor(new Color(colors.get(i)));
                    g.fillRect(x0, 0, x1 - x0, getHeight());
                }
                if (n > 0) {
                    int middle = n / 2;
                    int x0 = middle * getWidth() / n;
                    int x1 = (middle + 1) * getWidth() / n;
                    g.setColor(Colors.luma(colors.get(middle)) > 0.5 ? Color.BLACK : Color.WHITE);
                    g.drawRect(x0 + 1, 1, x1 - x0 - 3, getHeight() - 3);
                }
            } finally {
                g.dispose();
            }
        }
    }
}
