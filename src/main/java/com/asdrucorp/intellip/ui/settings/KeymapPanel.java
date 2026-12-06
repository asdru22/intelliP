package com.asdrucorp.intellip.ui.settings;

import com.asdrucorp.intellip.presenter.SettingsView;
import com.asdrucorp.intellip.settings.Shortcut;
import com.asdrucorp.intellip.ui.KeyBindings;
import com.formdev.flatlaf.FlatClientProperties;

import javax.swing.AbstractAction;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.KeyStroke;
import javax.swing.ListSelectionModel;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.DefaultTableCellRenderer;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dialog;
import java.awt.FlowLayout;
import java.awt.event.ActionEvent;
import java.awt.event.KeyAdapter;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * The Keymap page of the Settings tab: every action with its shortcuts, a filter by name or shortcut, and buttons to
 * add a shortcut (pressed in a small dialog), remove an action's shortcuts or reset them. Changed actions show in blue,
 * actions that share a shortcut where both work in red. Passive: every change goes to the settings listener.
 */
final class KeymapPanel extends JPanel {

    private static final String[] COLUMNS = {"Action", "Shortcuts", "Where"};

    private final Supplier<SettingsView.Listener> listener;
    private final RowModel model = new RowModel();
    private final JTable table = new JTable(model);
    private final JTextField filter = new JTextField(24);
    private final JButton add = new JButton("Add Shortcut…");
    private final JButton remove = new JButton("Remove Shortcuts");
    private final JButton reset = new JButton("Reset");
    private List<SettingsView.KeymapRow> rows = List.of();

    KeymapPanel(Supplier<SettingsView.Listener> listener) {
        super(new BorderLayout());
        this.listener = listener;
        setBorder(BorderFactory.createEmptyBorder(16, 24, 16, 24));

        JLabel title = new JLabel("Keymap");
        title.putClientProperty(FlatClientProperties.STYLE_CLASS, "h2");
        filter.putClientProperty(FlatClientProperties.PLACEHOLDER_TEXT, "Filter by action or shortcut");
        filter.putClientProperty(FlatClientProperties.TEXT_FIELD_SHOW_CLEAR_BUTTON, true);
        filter.getDocument().addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(DocumentEvent e) {
                model.refilter();
            }

            @Override
            public void removeUpdate(DocumentEvent e) {
                model.refilter();
            }

            @Override
            public void changedUpdate(DocumentEvent e) {
                model.refilter();
            }
        });
        JPanel north = new JPanel(new BorderLayout(0, 12));
        north.add(title, BorderLayout.NORTH);
        JPanel filterRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        filterRow.add(filter);
        north.add(filterRow, BorderLayout.CENTER);
        north.setBorder(BorderFactory.createEmptyBorder(0, 0, 8, 0));
        add(north, BorderLayout.NORTH);

        table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        table.setFillsViewportHeight(true);
        table.setShowGrid(false);
        table.setRowHeight(Math.max(table.getRowHeight(), 22));
        table.getTableHeader().setReorderingAllowed(false);
        table.setDefaultRenderer(Object.class, new RowRenderer());
        table.getColumnModel().getColumn(0).setPreferredWidth(260);
        table.getColumnModel().getColumn(1).setPreferredWidth(220);
        table.getColumnModel().getColumn(2).setPreferredWidth(120);
        table.getSelectionModel().addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting()) {
                updateButtons();
            }
        });
        table.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() == 2 && SwingUtilities.isLeftMouseButton(e) && table.rowAtPoint(e.getPoint()) >= 0) {
                    addShortcut();
                }
            }
        });
        // Enter on a row adds a shortcut, as a double click does; the table's own Enter only moves the selection.
        table.getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT)
                .put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0), "intellip.addShortcut");
        table.getActionMap().put("intellip.addShortcut", new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                addShortcut();
            }
        });
        JScrollPane scroll = new JScrollPane(table);
        add(scroll, BorderLayout.CENTER);

        add.addActionListener(_ -> addShortcut());
        remove.addActionListener(_ -> selected().ifPresent(row -> listener.get().onShortcutsRemoved(row.action())));
        reset.addActionListener(_ -> selected().ifPresent(row -> listener.get().onShortcutReset(row.action())));
        JButton resetAll = new JButton("Reset All");
        resetAll.addActionListener(_ -> {
            if (JOptionPane.showConfirmDialog(this, "Put every action back on its default shortcuts?", "Reset Keymap",
                    JOptionPane.OK_CANCEL_OPTION) == JOptionPane.OK_OPTION) {
                listener.get().onKeymapReset();
            }
        });
        JPanel buttons = new JPanel(new BorderLayout());
        JPanel left = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        left.add(add);
        left.add(Box.createHorizontalStrut(8));
        left.add(remove);
        left.add(Box.createHorizontalStrut(8));
        left.add(reset);
        buttons.add(left, BorderLayout.WEST);
        buttons.add(resetAll, BorderLayout.EAST);
        JLabel legend = SettingsForm.hint("Blue: changed from the default. Red: a shortcut another action also has where"
                + " both work. Double-click an action to add a shortcut.");
        JPanel south = new JPanel(new BorderLayout(0, 6));
        south.setBorder(BorderFactory.createEmptyBorder(8, 0, 0, 0));
        south.add(buttons, BorderLayout.NORTH);
        south.add(legend, BorderLayout.SOUTH);
        add(south, BorderLayout.SOUTH);
        updateButtons();
    }

    /** Shows the presenter's rows, keeping the selected action selected. */
    void show(List<SettingsView.KeymapRow> shown) {
        Optional<SettingsView.KeymapRow> before = selected();
        rows = List.copyOf(shown);
        model.refilter();
        before.ifPresent(row -> {
            int index = model.indexOf(row.action().name());
            if (index >= 0) {
                table.getSelectionModel().setSelectionInterval(index, index);
            }
        });
        updateButtons();
    }

    private Optional<SettingsView.KeymapRow> selected() {
        int index = table.getSelectedRow();
        return index < 0 ? Optional.empty() : Optional.of(model.row(table.convertRowIndexToModel(index)));
    }

    private void updateButtons() {
        Optional<SettingsView.KeymapRow> row = selected();
        add.setEnabled(row.isPresent());
        remove.setEnabled(row.filter(r -> !r.shortcuts().isEmpty()).isPresent());
        reset.setEnabled(row.filter(SettingsView.KeymapRow::modified).isPresent());
    }

    /** Asks for a key press, then adds it to the selected action, settling conflicts with the user first. */
    private void addShortcut() {
        Optional<SettingsView.KeymapRow> row = selected();
        if (row.isEmpty()) {
            return;
        }
        SettingsView.KeymapRow action = row.get();
        Optional<Shortcut> pressed = new ShortcutDialog(this, action).ask();
        if (pressed.isEmpty()) {
            return;
        }
        List<String> conflicts = listener.get().onShortcutProbed(action.action(), pressed.get());
        boolean removeConflicts = false;
        if (!conflicts.isEmpty()) {
            Object[] options = {"Remove from Others", "Keep Both", "Cancel"};
            int choice = JOptionPane.showOptionDialog(this, pressed.get().display() + " is also the shortcut of:\n  "
                            + String.join("\n  ", conflicts), "Shortcut Already Used", JOptionPane.YES_NO_CANCEL_OPTION,
                    JOptionPane.WARNING_MESSAGE, null, options, options[0]);
            if (choice != 0 && choice != 1) {
                return;
            }
            removeConflicts = choice == 0;
        }
        listener.get().onShortcutAdded(action.action(), pressed.get(), removeConflicts);
    }

    /** The visible rows: those whose action, shortcut or scope contains the filter text. */
    private final class RowModel extends AbstractTableModel {
        private List<SettingsView.KeymapRow> visible = List.of();

        void refilter() {
            String text = filter.getText().strip().toLowerCase(Locale.ROOT);
            List<SettingsView.KeymapRow> kept = new ArrayList<>();
            for (SettingsView.KeymapRow row : rows) {
                String haystack = (row.name() + " " + row.scope() + " " + String.join(" ", row.shortcuts()))
                        .toLowerCase(Locale.ROOT);
                if (text.isEmpty() || haystack.contains(text)) {
                    kept.add(row);
                }
            }
            visible = Collections.unmodifiableList(kept);
            fireTableDataChanged();
        }

        int indexOf(String actionId) {
            for (int i = 0; i < visible.size(); i++) {
                if (visible.get(i).action().name().equals(actionId)) {
                    return i;
                }
            }
            return -1;
        }

        SettingsView.KeymapRow row(int index) {
            return visible.get(index);
        }

        @Override
        public int getRowCount() {
            return visible.size();
        }

        @Override
        public int getColumnCount() {
            return COLUMNS.length;
        }

        @Override
        public String getColumnName(int column) {
            return COLUMNS[column];
        }

        @Override
        public Object getValueAt(int rowIndex, int column) {
            SettingsView.KeymapRow row = visible.get(rowIndex);
            return switch (column) {
                case 0 -> row.name();
                case 1 -> String.join(", ", row.shortcuts());
                default -> row.scope();
            };
        }
    }

    /** Blue for changed actions, red for conflicting ones, with the conflicts as tooltip. */
    private final class RowRenderer extends DefaultTableCellRenderer {
        @Override
        public Component getTableCellRendererComponent(JTable table, Object value, boolean isSelected, boolean hasFocus,
                                                       int row, int column) {
            super.getTableCellRendererComponent(table, value, isSelected, false, row, column);
            setBorder(BorderFactory.createEmptyBorder(0, 8, 0, 8));
            SettingsView.KeymapRow data = model.row(table.convertRowIndexToModel(row));
            Color color = null;
            if (!data.conflicts().isEmpty() && column != 2) {
                color = UIManager.getColor("Actions.Red");
            } else if (data.modified() && column != 2) {
                color = UIManager.getColor("Actions.Blue");
            }
            if (column == 2) {
                color = UIManager.getColor("Label.disabledForeground");
            }
            if (!isSelected) {
                setForeground(color != null ? color : table.getForeground());
            }
            setToolTipText(data.conflicts().isEmpty() ? null
                    : "<html>Also the shortcut of:<br>" + String.join("<br>", data.conflicts()) + "</html>");
            return this;
        }
    }

    /** A small modal dialog that turns the next key press into a shortcut. */
    private static final class ShortcutDialog {
        private final JDialog dialog;
        private final JTextField keys = new JTextField(22);
        private final JButton ok = new JButton("OK");
        private Shortcut pressed;
        private boolean accepted;

        ShortcutDialog(Component owner, SettingsView.KeymapRow action) {
            dialog = new JDialog(SwingUtilities.getWindowAncestor(owner), "Keyboard Shortcut",
                    Dialog.ModalityType.APPLICATION_MODAL);
            keys.setEditable(false);
            // Every key goes to the field, Tab included: it can be a shortcut too.
            keys.setFocusTraversalKeysEnabled(false);
            keys.putClientProperty(FlatClientProperties.PLACEHOLDER_TEXT, "Press the keys");
            keys.addKeyListener(new KeyAdapter() {
                @Override
                public void keyPressed(KeyEvent e) {
                    e.consume();
                    KeyBindings.shortcut(e).ifPresent(shortcut -> {
                        pressed = shortcut;
                        keys.setText(shortcut.display());
                        ok.setEnabled(true);
                    });
                }

                @Override
                public void keyTyped(KeyEvent e) {
                    e.consume();
                }
            });
            ok.setEnabled(false);
            ok.addActionListener(_ -> {
                accepted = true;
                dialog.dispose();
            });
            JButton cancel = new JButton("Cancel");
            cancel.addActionListener(_ -> dialog.dispose());

            JPanel content = new JPanel(new BorderLayout(0, 10));
            content.setBorder(BorderFactory.createEmptyBorder(14, 16, 12, 16));
            content.add(new JLabel("Press the shortcut for " + action.name() + " (" + action.scope() + "):"),
                    BorderLayout.NORTH);
            content.add(keys, BorderLayout.CENTER);
            JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
            buttons.add(ok);
            buttons.add(cancel);
            content.add(buttons, BorderLayout.SOUTH);
            dialog.setContentPane(content);
            dialog.pack();
            dialog.setResizable(false);
            dialog.setLocationRelativeTo(owner);
        }

        Optional<Shortcut> ask() {
            SwingUtilities.invokeLater(keys::requestFocusInWindow);
            dialog.setVisible(true);
            return accepted ? Optional.ofNullable(pressed) : Optional.empty();
        }
    }
}
