package com.asdrucorp.intellip.ui.pixelart;

import com.asdrucorp.intellip.presenter.PixelEditorView.SheetState;
import com.asdrucorp.intellip.presenter.PixelEditorView.SliceRow;
import com.formdev.flatlaf.FlatClientProperties;

import javax.swing.BorderFactory;
import javax.swing.Icon;
import javax.swing.JButton;
import javax.swing.JFileChooser;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSpinner;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.ListSelectionModel;
import javax.swing.SpinnerNumberModel;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.DefaultTableCellRenderer;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * The slices of a sprite sheet: the grid new slices snap to, the folder they are cut out into, and one row per slice
 * with its name (editable) and the file it becomes. Slices are drawn on the canvas with the slice tool.
 */
final class SlicesPanel extends JPanel {

    interface Listener {
        void selected(int index);

        void renamed(int index, String name);

        void removed(int index);

        void gridChanged(int size);

        void folderChanged(String folder);

        void fromGrid();

        void cutOut();
    }

    private static final int TABLE_HEIGHT = 130;

    private final Listener listener;
    private final SpinnerNumberModel grid = new SpinnerNumberModel(16, 1, 512, 1);
    private final JTextField folder = new JTextField();
    private final Rows rows = new Rows();
    private final JTable table = new JTable(rows);
    private final JLabel hint = new JLabel("Draw slices with the slice tool, or add one per grid cell");
    private final JButton remove;
    private final JButton cut;
    private SheetState state = new SheetState(List.of(), -1, 16, "", null, false);
    private boolean updating;

    SlicesPanel(Listener listener) {
        super(new BorderLayout(0, 4));
        this.listener = listener;
        setOpaque(false);

        JLabel title = new JLabel("Slices");
        title.putClientProperty(FlatClientProperties.STYLE_CLASS, "h4");
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 0, 0));
        buttons.setOpaque(false);
        buttons.add(button(PixelArtIcons.sliceGrid(), "Add a slice for every grid cell with pixels",
                listener::fromGrid));
        remove = button(PixelArtIcons.remove(), "Remove the selected slice", () -> {
            if (state.selected() >= 0) {
                listener.removed(state.selected());
            }
        });
        buttons.add(remove);
        cut = button(PixelArtIcons.cut(), "Cut out every slice into its file", listener::cutOut);
        buttons.add(cut);
        JPanel header = new JPanel(new BorderLayout());
        header.setOpaque(false);
        header.add(title, BorderLayout.WEST);
        header.add(buttons, BorderLayout.EAST);

        JPanel form = new JPanel(new GridBagLayout());
        form.setOpaque(false);
        GridBagConstraints c = new GridBagConstraints();
        c.insets = new Insets(0, 0, 4, 6);
        c.anchor = GridBagConstraints.WEST;
        form.add(new JLabel("Grid"), c);
        JSpinner gridSpinner = new JSpinner(grid);
        gridSpinner.setToolTipText("The cell size new slices snap to");
        grid.addChangeListener(_ -> {
            if (!updating) {
                listener.gridChanged(grid.getNumber().intValue());
            }
        });
        c.gridx = 1;
        c.gridwidth = 2;
        form.add(gridSpinner, c);
        c.gridx = 0;
        c.gridy = 1;
        c.gridwidth = 1;
        form.add(new JLabel("Folder"), c);
        folder.setToolTipText("Where the slices go, relative to the project; each slice's name is its file there");
        folder.putClientProperty(FlatClientProperties.PLACEHOLDER_TEXT, "resourcepack/assets/…/textures/item");
        folder.addActionListener(_ -> commitFolder());
        folder.addFocusListener(new FocusAdapter() {
            @Override
            public void focusLost(FocusEvent e) {
                commitFolder();
            }
        });
        c.gridx = 1;
        c.weightx = 1;
        c.fill = GridBagConstraints.HORIZONTAL;
        form.add(folder, c);
        c.gridx = 2;
        c.weightx = 0;
        c.fill = GridBagConstraints.NONE;
        c.insets = new Insets(0, 0, 4, 0);
        form.add(button(PixelArtIcons.open(), "Choose the folder…", this::chooseFolder), c);

        JPanel top = new JPanel(new BorderLayout(0, 4));
        top.setOpaque(false);
        top.add(header, BorderLayout.NORTH);
        top.add(form, BorderLayout.CENTER);
        add(top, BorderLayout.NORTH);

        table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        table.setFillsViewportHeight(true);
        table.putClientProperty("terminateEditOnFocusLost", true);
        table.getTableHeader().setReorderingAllowed(false);
        table.getColumnModel().getColumn(0).setPreferredWidth(90);
        table.getColumnModel().getColumn(1).setPreferredWidth(170);
        table.getColumnModel().getColumn(1).setCellRenderer(new FileRenderer());
        table.getSelectionModel().addListSelectionListener(e -> {
            if (!updating && !e.getValueIsAdjusting()) {
                listener.selected(table.getSelectedRow());
            }
        });
        JScrollPane scroll = new JScrollPane(table);
        scroll.setBorder(BorderFactory.createLineBorder(borderColor()));
        scroll.setPreferredSize(new Dimension(100, TABLE_HEIGHT));
        add(scroll, BorderLayout.CENTER);
        hint.putClientProperty(FlatClientProperties.STYLE_CLASS, "small");
        hint.setForeground(UIManager.getColor("Label.disabledForeground"));
        add(hint, BorderLayout.SOUTH);
    }

    /** When the side column is short of room, the list shrinks to a couple of rows and scrolls. */
    @Override
    public Dimension getMinimumSize() {
        return new Dimension(super.getMinimumSize().width, getPreferredSize().height - TABLE_HEIGHT + 56);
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

    private void commitFolder() {
        if (!updating && !folder.getText().strip().equals(state.folder())) {
            listener.folderChanged(folder.getText());
        }
    }

    private void chooseFolder() {
        Path start = state.folderPath();
        while (start != null && !Files.isDirectory(start)) {
            start = start.getParent();
        }
        JFileChooser chooser = new JFileChooser(start == null ? null : start.toFile());
        chooser.setDialogTitle("Folder for the Slices");
        chooser.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
        if (chooser.showDialog(SwingUtilities.getWindowAncestor(this), "Choose") == JFileChooser.APPROVE_OPTION) {
            listener.folderChanged(chooser.getSelectedFile().getAbsolutePath());
        }
    }

    void showSheet(SheetState sheet) {
        state = sheet;
        setVisible(sheet.shown());
        updating = true;
        try {
            grid.setValue(sheet.grid());
            if (!folder.hasFocus() || !folder.getText().strip().equals(sheet.folder())) {
                folder.setText(sheet.folder());
            }
            if (table.isEditing()) {
                table.getCellEditor().cancelCellEditing();
            }
            rows.fireTableDataChanged();
            if (sheet.selected() >= 0 && sheet.selected() < sheet.slices().size()) {
                table.setRowSelectionInterval(sheet.selected(), sheet.selected());
                table.scrollRectToVisible(table.getCellRect(sheet.selected(), 0, true));
            } else {
                table.clearSelection();
            }
        } finally {
            updating = false;
        }
        remove.setEnabled(sheet.selected() >= 0);
        cut.setEnabled(!sheet.slices().isEmpty());
        hint.setVisible(sheet.slices().isEmpty());
    }

    private final class Rows extends AbstractTableModel {
        @Override
        public int getRowCount() {
            return state.slices().size();
        }

        @Override
        public int getColumnCount() {
            return 2;
        }

        @Override
        public String getColumnName(int column) {
            return column == 0 ? "Name" : "File";
        }

        @Override
        public Object getValueAt(int row, int column) {
            SliceRow slice = state.slices().get(row);
            return column == 0 ? slice.name() : slice;
        }

        @Override
        public boolean isCellEditable(int row, int column) {
            return column == 0;
        }

        @Override
        public void setValueAt(Object value, int row, int column) {
            if (column == 0 && row < state.slices().size()) {
                listener.renamed(row, value == null ? "" : value.toString());
            }
        }
    }

    /** The file a slice becomes, in red when it cannot be cut out; the tooltip has its rectangle. */
    private static final class FileRenderer extends DefaultTableCellRenderer {
        @Override
        public Component getTableCellRendererComponent(JTable table, Object value, boolean selected, boolean focused,
                                                       int row, int column) {
            SliceRow slice = (SliceRow) value;
            super.getTableCellRendererComponent(table, slice.destination(), selected, focused, row, column);
            if (slice.problem()) {
                Color error = UIManager.getColor("Component.error.focusedBorderColor");
                setForeground(error != null ? error : Color.RED);
            } else if (!selected) {
                setForeground(table.getForeground());
            }
            setToolTipText(slice.destination() + "  (" + slice.width() + "×" + slice.height() + " at " + slice.x()
                    + ", " + slice.y() + ")");
            return this;
        }
    }
}
