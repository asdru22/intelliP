package com.asdrucorp.intellip.ui.pixelart;

import com.asdrucorp.intellip.pixelart.Colors;
import com.asdrucorp.intellip.pixelart.Pixels;
import com.asdrucorp.intellip.pixelart.Selection;
import com.asdrucorp.intellip.presenter.PixelEditorView;
import com.asdrucorp.intellip.presenter.Theme;
import com.asdrucorp.intellip.settings.KeyAction;
import com.asdrucorp.intellip.settings.SidebarWidths;
import com.asdrucorp.intellip.ui.KeyBindings;
import com.asdrucorp.intellip.ui.editor.EditorTheme;
import com.formdev.flatlaf.FlatClientProperties;

import javax.swing.AbstractAction;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.ButtonGroup;
import javax.swing.Icon;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JSpinner;
import javax.swing.JToggleButton;
import javax.swing.JToolBar;
import javax.swing.SpinnerNumberModel;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import javax.swing.text.JTextComponent;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.GridLayout;
import java.awt.Image;
import java.awt.Insets;
import java.awt.KeyboardFocusManager;
import java.awt.Toolkit;
import java.awt.datatransfer.Clipboard;
import java.awt.datatransfer.DataFlavor;
import java.awt.datatransfer.Transferable;
import java.awt.datatransfer.UnsupportedFlavorException;
import java.awt.event.ActionEvent;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Path;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;

/**
 * The pixel editor of one PNG tab, in the spirit of Aseprite: a tool bar above the canvas, the color panel, palette
 * and layers on the right, and a status line below. Passive: it shows what {@link PixelEditorView} tells it and forwards
 * every gesture and shortcut to the listener. Zoom, panning and the grids are its own.
 */
public final class PixelEditorPanel extends JPanel implements PixelEditorView {

    private static final Map<Tool, String> TOOL_NAMES = Map.of(
            Tool.PENCIL, "Pencil", Tool.ERASER, "Eraser", Tool.FILL, "Fill bucket",
            Tool.EYEDROPPER, "Eyedropper", Tool.LINE, "Line", Tool.SELECT, "Rectangle select",
            Tool.WAND, "Magic wand", Tool.MOVE, "Move selection or layer", Tool.SLICE, "Slice sprite sheet");
    private static final Map<Tool, KeyAction> TOOL_KEYS = Map.of(
            Tool.PENCIL, KeyAction.PENCIL, Tool.ERASER, KeyAction.ERASER, Tool.FILL, KeyAction.FILL,
            Tool.EYEDROPPER, KeyAction.EYEDROPPER, Tool.LINE, KeyAction.LINE, Tool.SELECT, KeyAction.RECTANGLE_SELECT,
            Tool.WAND, KeyAction.MAGIC_WAND, Tool.MOVE, KeyAction.MOVE, Tool.SLICE, KeyAction.SLICE);
    private static final Map<Tool, String> TOOL_HINTS = Map.of(
            Tool.EYEDROPPER, ", or hold Alt", Tool.SELECT, ": Shift adds, Ctrl subtracts, click deselects",
            Tool.WAND, ": Shift adds, Ctrl subtracts",
            Tool.SLICE, ": drag over grid cells to add a slice, drag a slice to move it, Delete removes it");
    private static final Map<Option, String> OPTION_NAMES = Map.of(
            Option.PIXEL_PERFECT, "Pixel-perfect strokes", Option.MIRROR_X, "Mirror left to right",
            Option.MIRROR_Y, "Mirror top to bottom", Option.CONTIGUOUS, "Fill and wand take only connected pixels");


    private Listener listener = new NoListener();
    private final PixelCanvas canvas;
    private final ColorPanel colors;
    private final PalettePanel palette;
    private final LayersPanel layers;
    private final PreviewPanel preview = new PreviewPanel();
    private final SlicesPanel slices;
    private final Map<Tool, JToggleButton> toolButtons = new EnumMap<>(Tool.class);
    private final Map<Option, JToggleButton> optionButtons = new EnumMap<>(Option.class);
    private final SpinnerNumberModel brush = new SpinnerNumberModel(1, 1, 8, 1);
    private final JButton undo = toolbarButton(PixelArtIcons.undo(), KeyBindings.withShortcut("Undo", KeyAction.UNDO));
    private final JButton redo = toolbarButton(PixelArtIcons.redo(), KeyBindings.withShortcut("Redo", KeyAction.REDO));
    private final JLabel position = new JLabel(" ");
    private final JLabel info = new JLabel(" ");
    private ToolState tool = new ToolState(Tool.PENCIL, 1, Set.of());
    private boolean updating;
    /** The side columns' widths: the palette's (0: as narrow as its swatches allow) and the right-hand one's. */
    private int paletteWidth = SidebarWidths.DEFAULT.palette();
    private int sideWidth = SidebarWidths.DEFAULT.side();
    private final JComponent side;

    public PixelEditorPanel() {
        super(new BorderLayout());
        canvas = new PixelCanvas(new PixelCanvas.Gestures() {
            @Override
            public void press(int x, int y, Button button, Modifiers modifiers) {
                listener.onPress(x, y, button, modifiers);
            }

            @Override
            public void drag(int x, int y) {
                listener.onDrag(x, y);
            }

            @Override
            public void release(int x, int y) {
                listener.onRelease(x, y);
            }

            @Override
            public void hover(int x, int y, boolean inside) {
                showPosition(x, y, inside);
            }

            @Override
            public void zoomed() {
                showInfo();
            }
        });
        colors = new ColorPanel(new ColorPanel.Listener() {
            @Override
            public void edited(int argb, boolean committed) {
                listener.onColorEdited(argb, committed);
            }

            @Override
            public void targetSelected(Button target) {
                listener.onColorTargetSelected(target);
            }

            @Override
            public void swapped() {
                listener.onColorsSwapped();
            }
        });
        palette = new PalettePanel(new PalettePanel.Listener() {
            @Override
            public void picked(int index, Button button) {
                listener.onSwatchPicked(index, button);
            }

            @Override
            public void editRequested(int index) {
                listener.onSwatchEditRequested(index);
            }

            @Override
            public void added() {
                listener.onSwatchAdded();
            }

            @Override
            public void removed(int index) {
                listener.onSwatchRemoved(index);
            }

            @Override
            public void moved(int from, int to) {
                listener.onSwatchMoved(from, to);
            }

            @Override
            public void sorted() {
                listener.onPaletteSorted();
            }

            @Override
            public void fromImage() {
                listener.onPaletteFromImage();
            }

            @Override
            public void copied(Path png) {
                listener.onPaletteCopied(png);
            }

            @Override
            public void saveRequested() {
                listener.onPaletteSaveRequested();
            }

            @Override
            public void menuRequested() {
                listener.onPaletteMenuRequested();
            }

            @Override
            public void loaded(String name) {
                listener.onPaletteLoaded(name);
            }

            @Override
            public void deleted(String name) {
                listener.onPaletteDeleted(name);
            }
        });
        slices = new SlicesPanel(new SlicesPanel.Listener() {
            @Override
            public void selected(int index) {
                listener.onSliceSelected(index);
            }

            @Override
            public void renamed(int index, String name) {
                listener.onSliceRenamed(index, name);
            }

            @Override
            public void removed(int index) {
                listener.onSliceRemoved(index);
            }

            @Override
            public void gridChanged(int size) {
                listener.onSliceGridChanged(size);
            }

            @Override
            public void folderChanged(String folder) {
                listener.onSliceFolderChanged(folder);
            }

            @Override
            public void fromGrid() {
                listener.onSlicesFromGrid();
            }

            @Override
            public void cutOut() {
                listener.onSlicesCutOut();
            }
        });
        layers = new LayersPanel(new LayersPanel.Listener() {
            @Override
            public void selected(int index) {
                listener.onLayerSelected(index);
            }

            @Override
            public void added() {
                listener.onLayerAdded();
            }

            @Override
            public void deleted() {
                listener.onLayerDeleted();
            }

            @Override
            public void duplicated() {
                listener.onLayerDuplicated();
            }

            @Override
            public void mergedDown() {
                listener.onLayerMergedDown();
            }

            @Override
            public void renamed(int index, String name) {
                listener.onLayerRenamed(index, name);
            }

            @Override
            public void visibilityChanged(int index, boolean visible) {
                listener.onLayerVisibilityChanged(index, visible);
            }

            @Override
            public void opacityChanged(int index, int opacity, boolean committed) {
                listener.onLayerOpacityChanged(index, opacity, committed);
            }

            @Override
            public void moved(int from, int to) {
                listener.onLayerMoved(from, to);
            }
        });

        add(toolBar(), BorderLayout.NORTH);
        JPanel center = new JPanel(new BorderLayout());
        center.add(canvas, BorderLayout.CENTER);
        palette.setBorder(BorderFactory.createEmptyBorder(6, 4, 6, 4));
        palette.setOpaque(true);
        JPanel paletteColumn = new JPanel(new BorderLayout());
        paletteColumn.add(palette, BorderLayout.CENTER);
        paletteColumn.add(new SidebarHandle(true, palette::getWidth, width -> {
            // As narrow as two buttons; the swatches shrink to fit.
            paletteWidth = Math.clamp(width, palette.minimumWidth(), SidebarWidths.MAX_PALETTE);
            palette.setChosenWidth(paletteWidth);
        }, this::resized), BorderLayout.EAST);
        center.add(paletteColumn, BorderLayout.WEST);
        JPanel status = new JPanel(new BorderLayout());
        status.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(1, 0, 0, 0, UIManager.getColor("Component.borderColor")),
                BorderFactory.createEmptyBorder(2, 8, 2, 8)));
        status.add(position, BorderLayout.WEST);
        status.add(info, BorderLayout.EAST);
        center.add(status, BorderLayout.SOUTH);
        add(center, BorderLayout.CENTER);
        side = sidePanel();
        JPanel sideColumn = new JPanel(new BorderLayout());
        sideColumn.add(new SidebarHandle(false, side::getWidth, width -> {
            sideWidth = Math.clamp(width, SidebarWidths.MIN_SIDE, SidebarWidths.MAX_SIDE);
            sizeSide();
        }, this::resized), BorderLayout.WEST);
        sideColumn.add(side, BorderLayout.CENTER);
        add(sideColumn, BorderLayout.EAST);
        sizeSide();
        installShortcuts();
    }

    private JComponent toolBar() {
        JToolBar bar = new JToolBar();
        bar.setFloatable(false);
        bar.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, 1, 0, UIManager.getColor("Component.borderColor")),
                BorderFactory.createEmptyBorder(2, 4, 2, 4)));
        ButtonGroup group = new ButtonGroup();
        for (Tool each : Tool.values()) {
            JToggleButton button = new JToggleButton(PixelArtIcons.tool(each));
            button.setToolTipText(KeyBindings.withShortcut(TOOL_NAMES.get(each), TOOL_KEYS.get(each))
                    + TOOL_HINTS.getOrDefault(each, ""));
            button.setFocusable(false);
            button.addActionListener(_ -> listener.onToolSelected(each));
            group.add(button);
            toolButtons.put(each, button);
            bar.add(button);
        }
        bar.addSeparator();
        bar.add(new JLabel("Size "));
        JSpinner size = new JSpinner(brush);
        size.setToolTipText("Brush size ([ and ])");
        size.setMaximumSize(new Dimension(56, 28));
        brush.addChangeListener(_ -> {
            if (!updating) {
                listener.onBrushSizeChanged(brush.getNumber().intValue());
            }
        });
        bar.add(size);
        bar.addSeparator();
        for (Option each : Option.values()) {
            JToggleButton button = new JToggleButton(PixelArtIcons.option(each));
            button.setToolTipText(OPTION_NAMES.get(each));
            button.setFocusable(false);
            button.addActionListener(_ -> listener.onOptionChanged(each, button.isSelected()));
            optionButtons.put(each, button);
            bar.add(button);
        }
        bar.addSeparator();
        undo.addActionListener(_ -> listener.onUndo());
        redo.addActionListener(_ -> listener.onRedo());
        bar.add(undo);
        bar.add(redo);
        JButton flipH = toolbarButton(PixelArtIcons.flip(true), "Flip horizontally (selection, or the whole image)");
        flipH.addActionListener(_ -> listener.onFlip(true));
        JButton flipV = toolbarButton(PixelArtIcons.flip(false), "Flip vertically (selection, or the whole image)");
        flipV.addActionListener(_ -> listener.onFlip(false));
        JButton resize = toolbarButton(PixelArtIcons.canvasSize(), "Canvas size…");
        resize.addActionListener(_ -> askCanvasSize());
        bar.add(flipH);
        bar.add(flipV);
        bar.add(resize);
        bar.addSeparator();
        JToggleButton grid = new JToggleButton(PixelArtIcons.grid(), true);
        grid.setToolTipText("Pixel grid");
        grid.setFocusable(false);
        grid.addActionListener(_ -> canvas.setGrid(grid.isSelected()));
        JToggleButton tiles = new JToggleButton(tileIcon(), false);
        tiles.setToolTipText("Tile grid (the slice grid, 16×16 unless changed)");
        tiles.setFocusable(false);
        tiles.addActionListener(_ -> canvas.setTileGrid(tiles.isSelected()));
        JToggleButton sliceOverlay = new JToggleButton(PixelArtIcons.sliceOutlines(), true);
        sliceOverlay.setToolTipText("Slice outlines and names");
        sliceOverlay.setFocusable(false);
        sliceOverlay.addActionListener(_ -> canvas.setSlicesShown(sliceOverlay.isSelected()));
        JButton fit = toolbarButton(PixelArtIcons.zoomFit(), "Fit to window");
        fit.addActionListener(_ -> canvas.fit());
        JButton actual = toolbarButton(PixelArtIcons.zoomActual(), "Actual size (100%)");
        actual.addActionListener(_ -> canvas.actualSize());
        bar.add(grid);
        bar.add(tiles);
        bar.add(sliceOverlay);
        bar.add(fit);
        bar.add(actual);
        return bar;
    }

    private static Icon tileIcon() {
        Icon grid = PixelArtIcons.grid();
        return new Icon() {
            @Override
            public void paintIcon(Component c, Graphics g, int x, int y) {
                grid.paintIcon(c, g, x, y);
                g.setFont(g.getFont().deriveFont(Font.BOLD, 7f));
                g.drawString("16", x + 9, y + 16);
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

    private static JButton toolbarButton(Icon icon, String tooltip) {
        JButton button = new JButton(icon);
        button.setToolTipText(tooltip);
        button.setFocusable(false);
        button.putClientProperty(FlatClientProperties.BUTTON_TYPE, FlatClientProperties.BUTTON_TYPE_TOOLBAR_BUTTON);
        return button;
    }

    /**
     * The right-hand column: preview, colors, layers and slices stacked at their preferred heights, without scrolling;
     * what is left stays empty below them.
     */
    private JComponent sidePanel() {
        JPanel side = new JPanel();
        side.setLayout(new BoxLayout(side, BoxLayout.Y_AXIS));
        side.setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));
        side.add(new Stacked(preview, 0));
        side.add(new Stacked(colors, 10));
        side.add(new Stacked(layers, 10));
        side.add(new Stacked(slices, 10));
        side.add(Box.createVerticalGlue());
        return side;
    }

    private void sizeSide() {
        side.setPreferredSize(new Dimension(sideWidth, 200));
        side.setMinimumSize(new Dimension(sideWidth, 0));
        side.revalidate();
    }

    /** A drag of a column's edge ended: the widths are kept. */
    private void resized() {
        listener.onSidebarsResized(paletteWidth, sideWidth);
    }

    @Override
    public void setSidebarWidths(int newPaletteWidth, int newSideWidth) {
        paletteWidth = newPaletteWidth;
        sideWidth = newSideWidth;
        palette.setChosenWidth(paletteWidth);
        sizeSide();
    }

    /**
     * One part of the right-hand column, {@code gap} below the part above it: as wide as the column, never taller than
     * it wants, and gone with its gap while the part is hidden.
     */
    private static final class Stacked extends JPanel {
        private final JComponent part;

        Stacked(JComponent part, int gap) {
            super(new BorderLayout());
            this.part = part;
            setOpaque(false);
            setBorder(BorderFactory.createEmptyBorder(gap, 0, 0, 0));
            setAlignmentX(LEFT_ALIGNMENT);
            add(part, BorderLayout.CENTER);
        }

        @Override
        public Dimension getPreferredSize() {
            return part.isVisible() ? super.getPreferredSize() : new Dimension(0, 0);
        }

        @Override
        public Dimension getMinimumSize() {
            return part.isVisible() ? new Dimension(0, part.getMinimumSize().height + getInsets().top)
                    : new Dimension(0, 0);
        }

        @Override
        public Dimension getMaximumSize() {
            return new Dimension(Integer.MAX_VALUE, getPreferredSize().height);
        }
    }

    // ----------------------------------------------------------------------------------------------------- shortcuts

    /** A shortcut that stays out of the way while a text field (hex, spinner) has the focus. */
    private abstract static class Shortcut extends AbstractAction {
        @Override
        public boolean accept(Object sender) {
            return !(KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner() instanceof JTextComponent)
                    && super.accept(sender);
        }
    }

    /** Binds a keymap action to this editor's keys; it stays out of the way while a text field has the focus. */
    private void bind(KeyAction action, Runnable handler) {
        KeyBindings.bind(this, WHEN_ANCESTOR_OF_FOCUSED_COMPONENT, action, new Shortcut() {
            @Override
            public void actionPerformed(ActionEvent e) {
                handler.run();
            }
        });
    }

    private void installShortcuts() {
        bind(KeyAction.PENCIL, () -> listener.onToolSelected(Tool.PENCIL));
        bind(KeyAction.ERASER, () -> listener.onToolSelected(Tool.ERASER));
        bind(KeyAction.FILL, () -> listener.onToolSelected(Tool.FILL));
        bind(KeyAction.EYEDROPPER, () -> listener.onToolSelected(Tool.EYEDROPPER));
        bind(KeyAction.LINE, () -> listener.onToolSelected(Tool.LINE));
        bind(KeyAction.RECTANGLE_SELECT, () -> listener.onToolSelected(Tool.SELECT));
        bind(KeyAction.MAGIC_WAND, () -> listener.onToolSelected(Tool.WAND));
        bind(KeyAction.MOVE, () -> listener.onToolSelected(Tool.MOVE));
        bind(KeyAction.SLICE, () -> listener.onToolSelected(Tool.SLICE));
        bind(KeyAction.SWAP_COLORS, () -> listener.onColorsSwapped());
        bind(KeyAction.BRUSH_SMALLER, () -> listener.onBrushSizeChanged(tool.brushSize() - 1));
        bind(KeyAction.BRUSH_LARGER, () -> listener.onBrushSizeChanged(tool.brushSize() + 1));
        bind(KeyAction.DELETE_SELECTION, () -> listener.onDeleteSelection());
        bind(KeyAction.UNDO, () -> listener.onUndo());
        bind(KeyAction.REDO, () -> listener.onRedo());
        bind(KeyAction.SELECT_ALL, () -> listener.onSelectAll());
        bind(KeyAction.DESELECT, () -> listener.onDeselect());
        bind(KeyAction.COPY, () -> listener.onCopy());
        bind(KeyAction.CUT, () -> listener.onCut());
        bind(KeyAction.PASTE, this::paste);
    }

    // ---------------------------------------------------------------------------------------------------- clipboard

    private void paste() {
        try {
            Clipboard clipboard = Toolkit.getDefaultToolkit().getSystemClipboard();
            if (!clipboard.isDataFlavorAvailable(DataFlavor.imageFlavor)) {
                return;
            }
            Image image = (Image) clipboard.getData(DataFlavor.imageFlavor);
            BufferedImage buffered = new BufferedImage(image.getWidth(null), image.getHeight(null),
                    BufferedImage.TYPE_INT_ARGB);
            Graphics2D g = buffered.createGraphics();
            g.drawImage(image, 0, 0, null);
            g.dispose();
            int width = buffered.getWidth();
            int height = buffered.getHeight();
            if (width <= 0 || height <= 0) {
                return;
            }
            int[] argb = buffered.getRGB(0, 0, width, height, null, 0, width);
            for (int i = 0; i < argb.length; i++) {
                if (argb[i] >>> 24 == 0) {
                    argb[i] = 0;
                }
            }
            listener.onPaste(new Pixels(width, height, argb));
        } catch (UnsupportedFlavorException | IOException | IllegalStateException e) {
            // Nothing pasteable: the clipboard is busy or holds no image.
        }
    }

    @Override
    public void copyToClipboard(Pixels image) {
        BufferedImage buffered = new BufferedImage(image.width(), image.height(), BufferedImage.TYPE_INT_ARGB);
        buffered.setRGB(0, 0, image.width(), image.height(), image.argb(), 0, image.width());
        Transferable transferable = new Transferable() {
            @Override
            public DataFlavor[] getTransferDataFlavors() {
                return new DataFlavor[]{DataFlavor.imageFlavor};
            }

            @Override
            public boolean isDataFlavorSupported(DataFlavor flavor) {
                return DataFlavor.imageFlavor.equals(flavor);
            }

            @Override
            public Object getTransferData(DataFlavor flavor) throws UnsupportedFlavorException {
                if (!isDataFlavorSupported(flavor)) {
                    throw new UnsupportedFlavorException(flavor);
                }
                return buffered;
            }
        };
        try {
            Toolkit.getDefaultToolkit().getSystemClipboard().setContents(transferable, null);
        } catch (IllegalStateException e) {
            // The clipboard is busy; the copy is lost, as in other programs.
        }
    }

    // ---------------------------------------------------------------------------------------------- canvas size dialog

    private void askCanvasSize() {
        int width = canvas.imageWidth();
        int height = canvas.imageHeight();
        if (width <= 0) {
            return;
        }
        SpinnerNumberModel widthModel = new SpinnerNumberModel(width, 1, 2048, 1);
        SpinnerNumberModel heightModel = new SpinnerNumberModel(height, 1, 2048, 1);
        JPanel anchors = new JPanel(new GridLayout(3, 3, 2, 2));
        ButtonGroup group = new ButtonGroup();
        JToggleButton[] cells = new JToggleButton[9];
        for (int i = 0; i < 9; i++) {
            JToggleButton cell = new JToggleButton();
            cell.setPreferredSize(new Dimension(22, 22));
            cell.setFocusable(false);
            group.add(cell);
            anchors.add(cell);
            cells[i] = cell;
        }
        cells[4].setSelected(true);
        JPanel form = new JPanel(new GridBagLayout());
        GridBagConstraints c = new GridBagConstraints();
        c.insets = new Insets(2, 2, 2, 8);
        c.anchor = GridBagConstraints.WEST;
        form.add(new JLabel("Width:"), c);
        form.add(new JSpinner(widthModel), c);
        c.gridy = 1;
        form.add(new JLabel("Height:"), c);
        form.add(new JSpinner(heightModel), c);
        c.gridy = 2;
        form.add(new JLabel("Anchor:"), c);
        form.add(anchors, c);
        int answer = JOptionPane.showConfirmDialog(SwingUtilities.getWindowAncestor(this), form, "Canvas Size",
                JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE);
        if (answer != JOptionPane.OK_OPTION) {
            return;
        }
        int anchor = 4;
        for (int i = 0; i < 9; i++) {
            if (cells[i].isSelected()) {
                anchor = i;
            }
        }
        listener.onCanvasSize(widthModel.getNumber().intValue(), heightModel.getNumber().intValue(),
                (anchor % 3) * 0.5, Math.floorDiv(anchor, 3) * 0.5);
    }

    // ------------------------------------------------------------------------------------------------------ status

    private int hoverX;
    private int hoverY;
    private boolean hoverInside;

    private void showPosition(int x, int y, boolean inside) {
        hoverX = x;
        hoverY = y;
        hoverInside = inside;
        OptionalInt color = canvas.colorAt(x, y);
        if (!inside || color.isEmpty()) {
            position.setText(" ");
            return;
        }
        int argb = color.getAsInt();
        position.setText(x + ", " + y + "    " + (Colors.alpha(argb) == 0 ? "transparent" : Colors.hex(argb)));
    }

    private void showInfo() {
        info.setText(canvas.imageWidth() + " × " + canvas.imageHeight() + "    " + Math.round(canvas.zoom() * 100) + "%");
    }

    // -------------------------------------------------------------------------------------------- PixelEditorView

    @Override
    public void setListener(Listener listener) {
        this.listener = listener;
    }

    @Override
    public void showImage(Pixels image) {
        canvas.showImage(image);
        preview.showImage(image);
        showInfo();
        if (hoverInside) {
            showPosition(hoverX, hoverY, true);
        }
    }

    @Override
    public void showSelection(Selection selection) {
        canvas.showSelection(selection);
    }

    @Override
    public void showLayers(List<LayerRow> rows, int active) {
        layers.showLayers(rows, active);
    }

    @Override
    public void showPalette(List<Integer> colorList, Set<Integer> used) {
        palette.showPalette(colorList, used);
    }

    @Override
    public void showColors(ColorState state) {
        colors.show(state);
        palette.showColors(state);
    }

    @Override
    public void showTool(ToolState state) {
        tool = state;
        updating = true;
        try {
            toolButtons.get(state.tool()).setSelected(true);
            brush.setValue(state.brushSize());
            optionButtons.forEach((option, button) -> button.setSelected(state.options().contains(option)));
        } finally {
            updating = false;
        }
        boolean brushTool = state.tool() == Tool.PENCIL || state.tool() == Tool.ERASER || state.tool() == Tool.LINE;
        canvas.setBrush(state.brushSize(), brushTool);
    }

    @Override
    public void showSheet(SheetState sheet) {
        slices.showSheet(sheet);
        // Slicing paints nothing: the slices take the color panel's room, so the column fits without scrolling.
        colors.setVisible(!sheet.shown());
        canvas.showSlices(sheet.slices(), sheet.selected(), sheet.grid(), tool.tool() == Tool.SLICE);
    }

    @Override
    public void showPaletteMenu(List<String> names) {
        palette.showMenu(names);
    }

    @Override
    public boolean confirm(String title, String message, String confirmLabel) {
        Object[] options = {confirmLabel, "Cancel"};
        return JOptionPane.showOptionDialog(SwingUtilities.getWindowAncestor(this), message, title,
                JOptionPane.YES_NO_OPTION, JOptionPane.QUESTION_MESSAGE, null, options, options[0]) == 0;
    }

    @Override
    public Optional<String> ask(String title, String message, String initial) {
        Object answer = JOptionPane.showInputDialog(SwingUtilities.getWindowAncestor(this), message, title,
                JOptionPane.QUESTION_MESSAGE, null, null, initial);
        return Optional.ofNullable(answer).map(Object::toString);
    }

    @Override
    public void showUndoRedo(boolean canUndo, boolean canRedo) {
        undo.setEnabled(canUndo);
        redo.setEnabled(canRedo);
    }

    @Override
    public void applyTheme(Theme theme) {
        canvas.setColors(EditorTheme.background(theme), theme != Theme.INTELLIJ);
        preview.setColors(EditorTheme.background(theme), theme != Theme.INTELLIJ);
    }

    @Override
    public boolean requestFocusInWindow() {
        return canvas.requestFocusInWindow();
    }

    /** Stops the selection animation; the tab is gone. */
    public void dispose() {
        canvas.dispose();
    }

    /** Before the presenter binds: gestures go nowhere. */
    private static final class NoListener implements Listener {
        @Override public void onPress(int x, int y, Button button, Modifiers modifiers) { }
        @Override public void onDrag(int x, int y) { }
        @Override public void onRelease(int x, int y) { }
        @Override public void onToolSelected(Tool tool) { }
        @Override public void onBrushSizeChanged(int size) { }
        @Override public void onOptionChanged(Option option, boolean enabled) { }
        @Override public void onColorEdited(int argb, boolean committed) { }
        @Override public void onColorTargetSelected(Button target) { }
        @Override public void onColorsSwapped() { }
        @Override public void onSwatchPicked(int index, Button button) { }
        @Override public void onSwatchEditRequested(int index) { }
        @Override public void onSwatchAdded() { }
        @Override public void onSwatchRemoved(int index) { }
        @Override public void onSwatchMoved(int from, int to) { }
        @Override public void onPaletteSorted() { }
        @Override public void onPaletteFromImage() { }
        @Override public void onPaletteCopied(Path png) { }
        @Override public void onPaletteSaveRequested() { }
        @Override public void onPaletteMenuRequested() { }
        @Override public void onPaletteLoaded(String name) { }
        @Override public void onPaletteDeleted(String name) { }
        @Override public void onSliceSelected(int index) { }
        @Override public void onSliceRenamed(int index, String name) { }
        @Override public void onSliceRemoved(int index) { }
        @Override public void onSliceGridChanged(int size) { }
        @Override public void onSliceFolderChanged(String folder) { }
        @Override public void onSlicesFromGrid() { }
        @Override public void onSlicesCutOut() { }
        @Override public void onSidebarsResized(int paletteWidth, int sideWidth) { }
        @Override public void onLayerSelected(int index) { }
        @Override public void onLayerAdded() { }
        @Override public void onLayerDeleted() { }
        @Override public void onLayerDuplicated() { }
        @Override public void onLayerMergedDown() { }
        @Override public void onLayerRenamed(int index, String name) { }
        @Override public void onLayerVisibilityChanged(int index, boolean visible) { }
        @Override public void onLayerOpacityChanged(int index, int opacity, boolean committed) { }
        @Override public void onLayerMoved(int from, int to) { }
        @Override public void onUndo() { }
        @Override public void onRedo() { }
        @Override public void onSelectAll() { }
        @Override public void onDeselect() { }
        @Override public void onDeleteSelection() { }
        @Override public void onCopy() { }
        @Override public void onCut() { }
        @Override public void onPaste(Pixels image) { }
        @Override public void onFlip(boolean horizontal) { }
        @Override public void onCanvasSize(int width, int height, double anchorX, double anchorY) { }
    }
}
