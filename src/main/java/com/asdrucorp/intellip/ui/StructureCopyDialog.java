package com.asdrucorp.intellip.ui;

import com.asdrucorp.intellip.presenter.StructureCopyView;
import com.asdrucorp.intellip.project.WorldStructures;
import com.formdev.flatlaf.FlatClientProperties;

import javax.swing.BorderFactory;
import javax.swing.DefaultCellEditor;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTable;
import javax.swing.KeyStroke;
import javax.swing.ListSelectionModel;
import javax.swing.UIManager;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.DefaultTableCellRenderer;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Frame;
import java.awt.event.KeyEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * The Copy Structures from World window (Tools → Copy Structures from World…). Non-modal and passive: the structures
 * table (check boxes pick what Copy Selected copies), the rules table (edited in place, reported whole) and the buttons
 * report to the {@link StructureCopyView.Listener}.
 */
public final class StructureCopyDialog extends JDialog implements StructureCopyView {

    private static final String[] RULE_COLUMNS = {"Source namespace", "Source folder", "Data pack", "Namespace", "Folder"};
    private static final String[] RULE_BLANKS = {"any", "any", "first data pack", "same", "none"};

    private final JLabel source = new JLabel(" ");
    private final StructuresModel structures = new StructuresModel();
    private final JTable structureTable = new JTable(structures);
    private final RulesModel rules = new RulesModel();
    private final JTable ruleTable = new JTable(rules);
    private final JComboBox<String> packs = new JComboBox<>();
    private final JButton addRule = new JButton("Add");
    private final JButton removeRule = new JButton("Remove");
    private final JButton upRule = new JButton("Up");
    private final JButton downRule = new JButton("Down");
    private final JLabel message = new JLabel(" ");
    private final JButton refresh = new JButton("Refresh");
    private final JButton copySelected = new JButton("Copy Selected");
    private final JButton copyAll = new JButton("Copy All");
    private final JButton close = new JButton("Close");

    private Listener listener;

    public StructureCopyDialog(Frame owner) {
        super(owner, "Copy Structures from World", false);
        setDefaultCloseOperation(DO_NOTHING_ON_CLOSE);
        addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent e) {
                listener.onCloseRequested();
            }
        });
        getRootPane().registerKeyboardAction(_ -> listener.onCloseRequested(),
                KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), JComponent.WHEN_IN_FOCUSED_WINDOW);

        source.setForeground(UIManager.getColor("Label.disabledForeground"));
        source.setBorder(BorderFactory.createEmptyBorder(10, 12, 6, 12));

        structureTable.setFillsViewportHeight(true);
        structureTable.setAutoCreateRowSorter(true);
        structureTable.getSelectionModel().setSelectionMode(ListSelectionModel.MULTIPLE_INTERVAL_SELECTION);
        structureTable.getColumnModel().getColumn(0).setMaxWidth(32);
        structureTable.getColumnModel().getColumn(1).setPreferredWidth(220);
        structureTable.getColumnModel().getColumn(2).setPreferredWidth(360);
        structureTable.getColumnModel().getColumn(3).setPreferredWidth(90);
        structureTable.getColumnModel().getColumn(3).setCellRenderer(new StatusRenderer());
        structureTable.getColumnModel().getColumn(2).setCellRenderer(new BlankRenderer("no rule takes it"));
        structureTable.registerKeyboardAction(_ -> toggleSelected(),
                KeyStroke.getKeyStroke(KeyEvent.VK_SPACE, 0), JComponent.WHEN_FOCUSED);

        ruleTable.setFillsViewportHeight(true);
        ruleTable.setSurrendersFocusOnKeystroke(true);
        ruleTable.putClientProperty("terminateEditOnFocusLost", Boolean.TRUE);
        ruleTable.getSelectionModel().setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        for (int column = 0; column < RULE_COLUMNS.length; column++) {
            ruleTable.getColumnModel().getColumn(column).setCellRenderer(new BlankRenderer(RULE_BLANKS[column]));
        }
        packs.setEditable(true);
        ruleTable.getColumnModel().getColumn(2).setCellEditor(new DefaultCellEditor(packs));
        ruleTable.setToolTipText("<html>Where structures go: the first rule whose source namespace and folder match a "
                + "structure decides.<br>The source folder is replaced by the folder: <code>rooms</code> → "
                + "<code>dungeon/rooms</code> copies <code>ns:rooms/a</code> to <code>dungeon/rooms/a</code>.<br>"
                + "Without rules every structure keeps its id and goes to the first data pack.</html>");
        ruleTable.getSelectionModel().addListSelectionListener(_ -> updateRuleButtons());

        JPanel structuresPanel = new JPanel(new BorderLayout());
        structuresPanel.add(title("Structures saved in the world"), BorderLayout.NORTH);
        structuresPanel.add(new JScrollPane(structureTable), BorderLayout.CENTER);

        JPanel rulesPanel = new JPanel(new BorderLayout());
        rulesPanel.add(title("Rules (first match wins; blank cells say what they mean)"), BorderLayout.NORTH);
        rulesPanel.add(new JScrollPane(ruleTable), BorderLayout.CENTER);
        JPanel ruleButtons = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 4));
        for (JButton button : List.of(addRule, removeRule, upRule, downRule)) {
            ruleButtons.add(button);
        }
        rulesPanel.add(ruleButtons, BorderLayout.SOUTH);

        JSplitPane split = new JSplitPane(JSplitPane.VERTICAL_SPLIT, structuresPanel, rulesPanel);
        split.setResizeWeight(0.65);
        split.setBorder(BorderFactory.createEmptyBorder(0, 12, 0, 12));

        JPanel footer = new JPanel(new BorderLayout(12, 0));
        footer.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(1, 0, 0, 0, UIManager.getColor("Component.borderColor")),
                BorderFactory.createEmptyBorder(10, 12, 10, 12)));
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        buttons.setOpaque(false);
        copyAll.setToolTipText("Copies every new or changed structure a rule takes");
        copySelected.setToolTipText("Copies the checked structures (Space checks the selected rows)");
        for (JButton button : List.of(refresh, copySelected, copyAll, close)) {
            buttons.add(button);
        }
        footer.add(message, BorderLayout.CENTER);
        footer.add(buttons, BorderLayout.EAST);

        JPanel content = new JPanel(new BorderLayout());
        content.add(source, BorderLayout.NORTH);
        content.add(split, BorderLayout.CENTER);
        content.add(footer, BorderLayout.SOUTH);
        content.setPreferredSize(new Dimension(860, 560));
        setContentPane(content);

        addRule.addActionListener(_ -> {
            stopEditing();
            List<WorldStructures.Rule> changed = new ArrayList<>(rules.rules);
            changed.add(WorldStructures.Rule.IDENTITY);
            rules.set(changed);
            ruleTable.getSelectionModel().setSelectionInterval(changed.size() - 1, changed.size() - 1);
            listener.onRulesChanged(changed);
        });
        removeRule.addActionListener(_ -> {
            stopEditing();
            int row = ruleTable.getSelectedRow();
            if (row >= 0) {
                List<WorldStructures.Rule> changed = new ArrayList<>(rules.rules);
                changed.remove(row);
                rules.set(changed);
                listener.onRulesChanged(changed);
            }
        });
        upRule.addActionListener(_ -> moveRule(-1));
        downRule.addActionListener(_ -> moveRule(1));
        refresh.addActionListener(_ -> listener.onRefreshRequested());
        copySelected.addActionListener(_ -> listener.onCopyRequested(List.copyOf(structures.checked())));
        copyAll.addActionListener(_ -> listener.onCopyAllRequested());
        close.addActionListener(_ -> listener.onCloseRequested());
        updateRuleButtons();
        updateCopyButtons();
    }

    private static JLabel title(String text) {
        JLabel label = new JLabel(text);
        label.putClientProperty(FlatClientProperties.STYLE_CLASS, "h4");
        label.setBorder(BorderFactory.createEmptyBorder(8, 0, 6, 0));
        return label;
    }

    private void stopEditing() {
        if (ruleTable.isEditing()) {
            ruleTable.getCellEditor().stopCellEditing();
        }
    }

    private void moveRule(int by) {
        stopEditing();
        int row = ruleTable.getSelectedRow();
        int to = row + by;
        if (row < 0 || to < 0 || to >= rules.rules.size()) {
            return;
        }
        List<WorldStructures.Rule> changed = new ArrayList<>(rules.rules);
        changed.add(to, changed.remove(row));
        rules.set(changed);
        ruleTable.getSelectionModel().setSelectionInterval(to, to);
        listener.onRulesChanged(changed);
    }

    private void updateRuleButtons() {
        int row = ruleTable.getSelectedRow();
        removeRule.setEnabled(row >= 0);
        upRule.setEnabled(row > 0);
        downRule.setEnabled(row >= 0 && row < rules.rules.size() - 1);
    }

    private void updateCopyButtons() {
        copySelected.setEnabled(!structures.checked().isEmpty());
        copyAll.setEnabled(structures.rows.stream().anyMatch(row -> row.status() == WorldStructures.Status.NEW
                || row.status() == WorldStructures.Status.CHANGED));
    }

    private void toggleSelected() {
        int[] selected = structureTable.getSelectedRows();
        if (selected.length == 0) {
            return;
        }
        boolean check = false;
        for (int view : selected) {
            Row row = structures.rows.get(structureTable.convertRowIndexToModel(view));
            check |= row.copyable() && !structures.checked.contains(row.id());
        }
        for (int view : selected) {
            int model = structureTable.convertRowIndexToModel(view);
            structures.setValueAt(check, model, 0);
        }
    }

    @Override
    public void setListener(Listener listener) {
        this.listener = listener;
    }

    @Override
    public void setSource(String text) {
        source.setText(text);
    }

    @Override
    public void setRows(List<Row> rows) {
        structures.set(rows);
        updateCopyButtons();
    }

    @Override
    public void setRules(List<WorldStructures.Rule> list) {
        stopEditing();
        int selected = ruleTable.getSelectedRow();
        rules.set(list);
        if (selected >= 0 && selected < list.size()) {
            ruleTable.getSelectionModel().setSelectionInterval(selected, selected);
        }
        updateRuleButtons();
    }

    @Override
    public void setPacks(List<String> names) {
        Object editing = packs.getEditor().getItem();
        packs.removeAllItems();
        packs.addItem("");
        names.forEach(packs::addItem);
        packs.getEditor().setItem(editing);
    }

    @Override
    public void setMessage(String text, boolean error) {
        message.setText(text == null || text.isEmpty() ? " " : text);
        Color red = UIManager.getColor("Actions.Red");
        message.setForeground(error ? (red == null ? Color.RED : red) : UIManager.getColor("Label.foreground"));
    }

    @Override
    public void open() {
        if (!isVisible()) {
            pack();
            setLocationRelativeTo(getOwner());
        }
        setVisible(true);
        toFront();
    }

    @Override
    public void close() {
        dispose();
    }

    /** The world's structures, with a check box per row that a rule takes. */
    private final class StructuresModel extends AbstractTableModel {
        private List<Row> rows = List.of();
        private final Set<String> checked = new HashSet<>();

        void set(List<Row> newRows) {
            rows = List.copyOf(newRows);
            Set<String> copyable = new HashSet<>();
            rows.stream().filter(Row::copyable).forEach(row -> copyable.add(row.id()));
            checked.retainAll(copyable);
            fireTableDataChanged();
        }

        List<String> checked() {
            return rows.stream().map(Row::id).filter(checked::contains).toList();
        }

        @Override
        public int getRowCount() {
            return rows.size();
        }

        @Override
        public int getColumnCount() {
            return 4;
        }

        @Override
        public String getColumnName(int column) {
            return switch (column) {
                case 0 -> "";
                case 1 -> "Structure";
                case 2 -> "Copies to";
                default -> "Status";
            };
        }

        @Override
        public Class<?> getColumnClass(int column) {
            return column == 0 ? Boolean.class : column == 3 ? WorldStructures.Status.class : String.class;
        }

        @Override
        public boolean isCellEditable(int row, int column) {
            return column == 0 && rows.get(row).copyable();
        }

        @Override
        public Object getValueAt(int row, int column) {
            Row value = rows.get(row);
            return switch (column) {
                case 0 -> checked.contains(value.id());
                case 1 -> value.id();
                case 2 -> value.destination();
                default -> value.status();
            };
        }

        @Override
        public void setValueAt(Object value, int row, int column) {
            if (column != 0 || !rows.get(row).copyable()) {
                return;
            }
            if (Boolean.TRUE.equals(value)) {
                checked.add(rows.get(row).id());
            } else {
                checked.remove(rows.get(row).id());
            }
            fireTableCellUpdated(row, column);
            updateCopyButtons();
        }
    }

    /** The rules, edited in place; every edit reports the whole list. */
    private final class RulesModel extends AbstractTableModel {
        private List<WorldStructures.Rule> rules = List.of();

        void set(List<WorldStructures.Rule> newRules) {
            rules = List.copyOf(newRules);
            fireTableDataChanged();
        }

        @Override
        public int getRowCount() {
            return rules.size();
        }

        @Override
        public int getColumnCount() {
            return RULE_COLUMNS.length;
        }

        @Override
        public String getColumnName(int column) {
            return RULE_COLUMNS[column];
        }

        @Override
        public boolean isCellEditable(int row, int column) {
            return true;
        }

        @Override
        public Object getValueAt(int row, int column) {
            WorldStructures.Rule rule = rules.get(row);
            return switch (column) {
                case 0 -> rule.sourceNamespace();
                case 1 -> rule.sourceFolder();
                case 2 -> rule.pack();
                case 3 -> rule.namespace();
                default -> rule.folder();
            };
        }

        @Override
        public void setValueAt(Object value, int row, int column) {
            String text = value == null ? "" : value.toString();
            WorldStructures.Rule rule = rules.get(row);
            WorldStructures.Rule changed = switch (column) {
                case 0 -> new WorldStructures.Rule(text, rule.sourceFolder(), rule.pack(), rule.namespace(), rule.folder());
                case 1 -> new WorldStructures.Rule(rule.sourceNamespace(), text, rule.pack(), rule.namespace(), rule.folder());
                case 2 -> new WorldStructures.Rule(rule.sourceNamespace(), rule.sourceFolder(), text, rule.namespace(), rule.folder());
                case 3 -> new WorldStructures.Rule(rule.sourceNamespace(), rule.sourceFolder(), rule.pack(), text, rule.folder());
                default -> new WorldStructures.Rule(rule.sourceNamespace(), rule.sourceFolder(), rule.pack(), rule.namespace(), text);
            };
            if (changed.equals(rule)) {
                return;
            }
            List<WorldStructures.Rule> list = new ArrayList<>(rules);
            list.set(row, changed);
            rules = List.copyOf(list);
            fireTableRowsUpdated(row, row);
            listener.onRulesChanged(rules);
        }
    }

    /** Blank cells show what blank means, dimmed and in italics. */
    private static final class BlankRenderer extends DefaultTableCellRenderer {
        private final String blank;

        BlankRenderer(String blank) {
            this.blank = blank;
        }

        @Override
        public Component getTableCellRendererComponent(JTable table, Object value, boolean selected, boolean focused,
                                                       int row, int column) {
            boolean empty = value == null || value.toString().isEmpty();
            super.getTableCellRendererComponent(table, empty ? blank : value, selected, focused, row, column);
            setFont(table.getFont().deriveFont(empty ? Font.ITALIC : Font.PLAIN));
            if (empty && !selected) {
                setForeground(UIManager.getColor("Label.disabledForeground"));
            }
            return this;
        }
    }

    /** Status colored like changes in the Git tool window: new green, changed blue, the rest dim. */
    private static final class StatusRenderer extends DefaultTableCellRenderer {
        @Override
        public Component getTableCellRendererComponent(JTable table, Object value, boolean selected, boolean focused,
                                                       int row, int column) {
            WorldStructures.Status status = (WorldStructures.Status) value;
            String text = switch (status) {
                case NEW -> "new";
                case CHANGED -> "changed";
                case UP_TO_DATE -> "up to date";
                case NO_RULE -> "no rule";
            };
            super.getTableCellRendererComponent(table, text, selected, focused, row, column);
            if (!selected) {
                Color color = switch (status) {
                    case NEW -> UIManager.getColor("Actions.Green");
                    case CHANGED -> UIManager.getColor("Actions.Blue");
                    default -> UIManager.getColor("Label.disabledForeground");
                };
                setForeground(color == null ? table.getForeground() : color);
            }
            return this;
        }
    }
}
