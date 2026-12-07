package com.asdrucorp.intellip.ui.pixelart;

import com.asdrucorp.intellip.pixelart.Colors;
import com.asdrucorp.intellip.presenter.PixelEditorView.Button;
import com.asdrucorp.intellip.presenter.PixelEditorView.ColorState;
import com.formdev.flatlaf.FlatClientProperties;

import javax.swing.Icon;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JFileChooser;
import javax.swing.JMenu;
import javax.swing.JMenuItem;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.ToolTipManager;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import javax.swing.filechooser.FileNameExtensionFilter;
import java.awt.BasicStroke;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.GridLayout;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Insets;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.io.File;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;

/**
 * The image's own palette, as a narrow column left of the canvas like Aseprite's: its buttons on top, then the swatches
 * in two columns, or as many more as a long palette needs to fit the height without scrolling. Click to pick (left: primary, right: secondary), double-click to edit in the color panel, drag to
 * reorder; a dot marks colors the image uses.
 */
final class PalettePanel extends JPanel {

    interface Listener {
        void picked(int index, Button button);

        void editRequested(int index);

        void added();

        void removed(int index);

        void moved(int from, int to);

        void sorted();

        void fromImage();

        void copied(Path png);

        void saveRequested();

        /** The saved palettes button was pressed: the menu opens with {@link #showMenu}. */
        void menuRequested();

        void loaded(String name);

        void deleted(String name);
    }

    /** The folder "Copy palette from…" opened last, shared by every pixel editor. */
    private static File lastFolder;

    private final Listener listener;
    private final Swatches swatches = new Swatches();
    private final JButton remove;
    private final JButton library;
    /** The swatch columns the panel was last sized for. */
    private int laidOutColumns = Swatches.COLUMNS;
    private final JPanel buttons = new JPanel(new GridLayout(0, 2, 0, 0));
    /** The width the user dragged the column to, or 0; never narrower than the swatches need. */
    private int chosenWidth;

    PalettePanel(Listener listener) {
        super(new BorderLayout(0, 6));
        this.listener = listener;
        setOpaque(false);
        setToolTipText("Palette of this image");
        buttons.setOpaque(false);
        buttons.add(button(PixelArtIcons.add(), "Add the primary color", listener::added));
        remove = button(PixelArtIcons.remove(), "Remove the selected swatch", () -> {
            if (swatches.selected >= 0) {
                listener.removed(swatches.selected);
            }
        });
        buttons.add(remove);
        buttons.add(button(PixelArtIcons.sort(), "Sort by hue and lightness", listener::sorted));
        buttons.add(button(PixelArtIcons.fromImage(), "Add the colors the image uses", listener::fromImage));
        buttons.add(button(PixelArtIcons.open(), "Copy the palette of another PNG…", this::chooseOther));
        buttons.add(button(PixelArtIcons.save(), "Save this palette with the project…", listener::saveRequested));
        library = button(PixelArtIcons.palettes(), "Load a saved palette", listener::menuRequested);
        buttons.add(library);
        add(buttons, BorderLayout.NORTH);
        add(swatches, BorderLayout.CENTER);
        // The number of columns follows the height: a taller or shorter window may need the column wider or narrower.
        // Only the height counts, so widening the column never feeds back into how wide it has to be.
        addComponentListener(new ComponentAdapter() {
            @Override
            public void componentResized(ComponentEvent e) {
                int columns = neededColumns();
                if (columns != laidOutColumns) {
                    laidOutColumns = columns;
                    revalidate();
                }
            }
        });
    }

    /** As wide as the swatches need, or as the user dragged it when wider. */
    @Override
    public Dimension getPreferredSize() {
        int width = chosenWidth > 0 ? Math.max(chosenWidth, minimumWidth()) : neededWidth();
        return new Dimension(width, super.getPreferredSize().height);
    }

    /** The narrowest a dragged column gets: two buttons to a row; the swatches shrink to fit. */
    int minimumWidth() {
        Insets insets = getInsets();
        return 2 * buttons.getComponent(0).getPreferredSize().width + insets.left + insets.right;
    }

    /** The column's width until the user drags it: two buttons, and every full-size swatch fitting the height. */
    int neededWidth() {
        Insets insets = getInsets();
        int buttonWidth = 2 * buttons.getComponent(0).getPreferredSize().width;
        int swatchesWidth = neededColumns() * (Swatches.CELL + Swatches.GAP);
        return Math.max(buttonWidth, swatchesWidth) + insets.left + insets.right;
    }

    /**
     * The swatch columns the height needs: the swatches fit below the buttons laid out two to a row, the tallest they
     * get, whatever the column's width. Never fewer than two.
     */
    int neededColumns() {
        if (getHeight() <= 0) {
            return Swatches.COLUMNS;
        }
        Insets insets = getInsets();
        int buttonRows = (buttons.getComponentCount() + 1) / 2;
        int height = getHeight() - insets.top - insets.bottom - ((BorderLayout) getLayout()).getVgap()
                - buttonRows * buttons.getComponent(0).getPreferredSize().height;
        int rows = Math.max(1, (height + Swatches.GAP) / (Swatches.CELL + Swatches.GAP));
        return Math.max(Swatches.COLUMNS, (swatches.colors.size() + rows - 1) / rows);
    }

    /** The width the user dragged the column to; 0 for {@link #neededWidth()}. */
    void setChosenWidth(int width) {
        chosenWidth = width;
        revalidate();
    }

    /** The buttons fill rows as wide as the column before wrapping to another. */
    @Override
    public void doLayout() {
        Insets insets = getInsets();
        int buttonWidth = Math.max(1, buttons.getComponent(0).getPreferredSize().width);
        int columns = Math.clamp((getWidth() - insets.left - insets.right) / buttonWidth, 2,
                buttons.getComponentCount());
        GridLayout grid = (GridLayout) buttons.getLayout();
        if (grid.getColumns() != columns) {
            grid.setColumns(columns);
            buttons.invalidate();
        }
        super.doLayout();
    }

    private static JButton button(Icon icon, String tooltip, Runnable action) {
        JButton button = new JButton(icon);
        button.setToolTipText(tooltip);
        button.putClientProperty(FlatClientProperties.BUTTON_TYPE, FlatClientProperties.BUTTON_TYPE_TOOLBAR_BUTTON);
        button.setFocusable(false);
        button.addActionListener(_ -> action.run());
        return button;
    }

    private void chooseOther() {
        JFileChooser chooser = new JFileChooser(lastFolder);
        chooser.setDialogTitle("Copy Palette From");
        chooser.setFileFilter(new FileNameExtensionFilter("PNG images", "png"));
        if (chooser.showOpenDialog(SwingUtilities.getWindowAncestor(this)) == JFileChooser.APPROVE_OPTION) {
            lastFolder = chooser.getSelectedFile().getParentFile();
            listener.copied(chooser.getSelectedFile().toPath());
        }
    }

    /** The saved palettes, below their button: click one to load it. */
    void showMenu(List<String> names) {
        JPopupMenu menu = new JPopupMenu();
        if (names.isEmpty()) {
            JMenuItem none = new JMenuItem("No saved palettes");
            none.setEnabled(false);
            menu.add(none);
        }
        for (String name : names) {
            JMenuItem item = new JMenuItem(name);
            item.setToolTipText("Replace this image's palette with " + name);
            item.addActionListener(_ -> listener.loaded(name));
            menu.add(item);
        }
        menu.addSeparator();
        JMenuItem save = new JMenuItem("Save Palette As…");
        save.addActionListener(_ -> listener.saveRequested());
        menu.add(save);
        if (!names.isEmpty()) {
            JMenu delete = new JMenu("Delete");
            for (String name : names) {
                JMenuItem item = new JMenuItem(name);
                item.addActionListener(_ -> listener.deleted(name));
                delete.add(item);
            }
            menu.add(delete);
        }
        menu.show(library, 0, library.getHeight());
    }

    void showPalette(List<Integer> colors, Set<Integer> used) {
        swatches.colors = colors;
        swatches.used = used;
        if (swatches.selected >= colors.size()) {
            swatches.selected = -1;
        }
        remove.setEnabled(swatches.selected >= 0);
        revalidate();
        swatches.repaint();
    }

    void showColors(ColorState state) {
        swatches.state = state;
        if (state.editingSwatch() >= 0) {
            swatches.selected = state.editingSwatch();
            remove.setEnabled(true);
        }
        swatches.repaint();
    }

    /** The swatch grid. */
    private final class Swatches extends JComponent {
        static final int CELL = 20;
        static final int GAP = 2;
        /** The smallest a swatch gets in a narrow column. */
        static final int MIN_CELL = 8;
        static final int COLUMNS = 2;
        List<Integer> colors = List.of();
        Set<Integer> used = Set.of();
        ColorState state = new ColorState(0, 0, Button.PRIMARY, -1);
        /** The swatch clicked last (for Remove), or -1. */
        int selected = -1;
        private int pressed = -1;
        private int dropAt = -1;

        Swatches() {
            ToolTipManager.sharedInstance().registerComponent(this);
            MouseAdapter mouse = new MouseAdapter() {
                @Override
                public void mousePressed(MouseEvent e) {
                    int index = indexAt(e.getX(), e.getY());
                    if (e.isPopupTrigger()) {
                        menu(e, index);
                        return;
                    }
                    if (index < 0) {
                        return;
                    }
                    selected = index;
                    remove.setEnabled(true);
                    if (SwingUtilities.isLeftMouseButton(e) && e.getClickCount() == 2) {
                        listener.editRequested(index);
                        return;
                    }
                    pressed = SwingUtilities.isLeftMouseButton(e) ? index : -1;
                    listener.picked(index, SwingUtilities.isRightMouseButton(e) ? Button.SECONDARY : Button.PRIMARY);
                    repaint();
                }

                @Override
                public void mouseDragged(MouseEvent e) {
                    if (pressed >= 0) {
                        int target = insertionAt(e.getX(), e.getY());
                        if (target != dropAt) {
                            dropAt = target;
                            repaint();
                        }
                    }
                }

                @Override
                public void mouseReleased(MouseEvent e) {
                    if (e.isPopupTrigger()) {
                        menu(e, indexAt(e.getX(), e.getY()));
                        return;
                    }
                    int from = pressed;
                    int to = dropAt;
                    pressed = -1;
                    dropAt = -1;
                    repaint();
                    if (from >= 0 && to >= 0 && to != from && to != from + 1) {
                        int target = to > from ? to - 1 : to;
                        selected = target;
                        listener.moved(from, target);
                    }
                }
            };
            addMouseListener(mouse);
            addMouseMotionListener(mouse);
        }

        private void menu(MouseEvent e, int index) {
            JPopupMenu menu = new JPopupMenu();
            if (index >= 0) {
                selected = index;
                JMenuItem edit = new JMenuItem("Edit Color");
                edit.addActionListener(_ -> listener.editRequested(index));
                JMenuItem asSecondary = new JMenuItem("Use as Secondary Color");
                asSecondary.addActionListener(_ -> listener.picked(index, Button.SECONDARY));
                JMenuItem delete = new JMenuItem("Remove");
                delete.addActionListener(_ -> listener.removed(index));
                menu.add(edit);
                menu.add(asSecondary);
                menu.add(delete);
                menu.addSeparator();
            }
            JMenuItem add = new JMenuItem("Add Primary Color");
            add.addActionListener(_ -> listener.added());
            menu.add(add);
            menu.show(this, e.getX(), e.getY());
        }

        /**
         * The side of a swatch: {@link #CELL}, or smaller (down to {@link #MIN_CELL}) when the column is too narrow for
         * every swatch to fit its height at full size.
         */
        int swatchSize() {
            int width = getWidth();
            int height = getHeight();
            if (width <= 0 || height <= 0 || colors.isEmpty()) {
                return CELL;
            }
            for (int size = CELL; size > MIN_CELL; size--) {
                long columns = Math.max(1, (width + GAP) / (size + GAP));
                long rows = Math.max(1, (height + GAP) / (size + GAP));
                if (columns * rows >= colors.size()) {
                    return size;
                }
            }
            return MIN_CELL;
        }

        /** As many as fit the width. */
        int columns() {
            return getWidth() <= 0 ? COLUMNS : Math.max(1, (getWidth() + GAP) / (swatchSize() + GAP));
        }

        private Rectangle cell(int index) {
            return cell(index, swatchSize(), columns());
        }

        private static Rectangle cell(int index, int size, int columns) {
            return new Rectangle(index % columns * (size + GAP), index / columns * (size + GAP), size, size);
        }

        private int indexAt(int x, int y) {
            for (int i = 0; i < colors.size(); i++) {
                if (cell(i).contains(x, y)) {
                    return i;
                }
            }
            return -1;
        }

        /** Where a dragged swatch would go: before the swatch under the mouse, or after the last one. */
        private int insertionAt(int x, int y) {
            int size = swatchSize();
            for (int i = 0; i < colors.size(); i++) {
                Rectangle r = cell(i);
                if (y >= r.y && y < r.y + size + GAP && x < r.x + size / 2) {
                    return i;
                }
                if (y >= r.y && y < r.y + size + GAP && x < r.x + size + GAP
                        && (i + 1 >= colors.size() || cell(i + 1).y != r.y)) {
                    return i + 1;
                }
            }
            return colors.size();
        }

        @Override
        public Dimension getPreferredSize() {
            int columns = columns();
            int size = swatchSize();
            int rows = Math.max(1, (colors.size() + columns - 1) / columns);
            return new Dimension(columns * (size + GAP), rows * (size + GAP));
        }

        @Override
        public Dimension getMinimumSize() {
            return new Dimension(COLUMNS * (CELL + GAP), CELL);
        }

        @Override
        public String getToolTipText(MouseEvent e) {
            int index = indexAt(e.getX(), e.getY());
            if (index < 0) {
                return colors.isEmpty() ? "Empty: add the primary color with +" : null;
            }
            int color = colors.get(index);
            return Colors.hex(color) + (used.contains(color) ? " (used in the image)" : "");
        }

        @Override
        protected void paintComponent(Graphics graphics) {
            Graphics2D g = (Graphics2D) graphics.create();
            try {
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                Color accent = UIManager.getColor("Component.focusColor");
                int size = swatchSize();
                int columns = columns();
                for (int i = 0; i < colors.size(); i++) {
                    Rectangle r = cell(i, size, columns);
                    int color = colors.get(i);
                    ColorPanel.paintChecker(g, r.x, r.y, r.width, r.height, 4);
                    g.setColor(new Color(color, true));
                    g.fillRect(r.x, r.y, r.width, r.height);
                    if (used.contains(color)) {
                        g.setColor(Colors.luma(color) > 0.55 && Colors.alpha(color) > 100 ? Color.BLACK : Color.WHITE);
                        int dot = size >= 14 ? 4 : 3;
                        g.fillOval(r.x + r.width - dot - 2, r.y + r.height - dot - 2, dot, dot);
                    }
                    boolean editing = i == state.editingSwatch();
                    if (editing || i == selected) {
                        g.setStroke(new BasicStroke(editing ? 2f : 1f));
                        g.setColor(accent != null ? accent : new Color(0x3592C4));
                        g.drawRect(r.x, r.y, r.width - 1, r.height - 1);
                    }
                }
                if (dropAt >= 0) {
                    Rectangle r = dropAt < colors.size() ? cell(dropAt)
                            : new Rectangle(cell(colors.size() - 1).x + size + GAP, cell(colors.size() - 1).y, 0, size);
                    g.setColor(accent != null ? accent : Color.CYAN);
                    g.fillRect(r.x - GAP, r.y, 2, size);
                }
            } finally {
                g.dispose();
            }
        }
    }
}
