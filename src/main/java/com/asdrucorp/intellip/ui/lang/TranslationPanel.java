package com.asdrucorp.intellip.ui.lang;

import com.asdrucorp.intellip.language.lang.TranslationTable;
import com.asdrucorp.intellip.presenter.Theme;
import com.asdrucorp.intellip.presenter.TranslationView;
import com.asdrucorp.intellip.ui.editor.EditorModeIcons;
import com.asdrucorp.intellip.ui.editor.EditorTheme;
import com.formdev.flatlaf.FlatClientProperties;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Component;

import javax.swing.BorderFactory;
import javax.swing.ButtonGroup;
import javax.swing.DefaultCellEditor;
import javax.swing.Icon;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.JToggleButton;
import javax.swing.ListSelectionModel;
import javax.swing.RowFilter;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.TableColumn;
import javax.swing.table.TableRowSorter;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Point;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.EnumMap;
import java.util.EventObject;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Consumer;

/**
 * The translation table of a {@code lang/} folder, shown instead of the editor in Table mode. Passive: it renders the
 * table the presenter gives it, tints missing translations, and reports cell edits, Ctrl+clicks on missing cells and
 * the mode picked in its Raw / Table switch, which sits in the editor tab's header. Filtering (search, only missing) is
 * presentation and stays in the view.
 */
@Component
@Lazy
public final class TranslationPanel extends JPanel implements TranslationView {

    private static final int KEY_COLUMN_WIDTH = 280;
    private static final int LANGUAGE_COLUMN_WIDTH = 240;

    private final JPanel modeSwitch = new JPanel(new FlowLayout(FlowLayout.RIGHT, 2, 0));
    private final Map<Mode, JToggleButton> modeButtons = new EnumMap<>(Mode.class);
    private final Model model = new Model();
    private final TableRowSorter<Model> sorter = new TableRowSorter<>(model);
    private final JTable table = new FittingTable(model);
    private final JScrollPane scroll = new JScrollPane(table);
    private final JLabel summary = new JLabel();
    private final JLabel notice = new JLabel();
    private final JTextField search = new JTextField(18);
    private final JToggleButton onlyMissing = new JToggleButton("Only missing");

    private Listener listener = new Listener() {
        @Override
        public void onModeSelected(Mode mode) {
        }

        @Override
        public void onValueEdited(String key, String language, String value) {
        }

        @Override
        public void onMissingActivated(String key, String language) {
        }
    };
    private Consumer<Mode> layoutHandler = mode -> { };

    public TranslationPanel() {
        super(new BorderLayout());
        createModeSwitch();
        add(createToolbar(), BorderLayout.NORTH);

        table.setRowSorter(sorter);
        table.setFillsViewportHeight(true);
        table.setAutoResizeMode(JTable.AUTO_RESIZE_SUBSEQUENT_COLUMNS);
        table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        table.setCellSelectionEnabled(true);
        table.setSurrendersFocusOnKeystroke(true);
        table.getTableHeader().setReorderingAllowed(false);
        table.putClientProperty(FlatClientProperties.STYLE, "showHorizontalLines: true; showVerticalLines: true");
        table.setDefaultRenderer(Object.class, new CellRenderer());
        JTextField field = new JTextField();
        field.setFont(EditorTheme.editorFont());
        field.setBorder(BorderFactory.createEmptyBorder(0, 4, 0, 4));
        DefaultCellEditor editor = new DefaultCellEditor(field);
        editor.setClickCountToStart(2);
        table.setDefaultEditor(Object.class, editor);
        table.setRowHeight(table.getFontMetrics(EditorTheme.editorFont()).getHeight() + 8);
        MouseAdapter mouse = new MouseAdapter() {
            @Override
            public void mousePressed(MouseEvent e) {
                Cell cell = missingCellAt(e);
                if (cell != null && SwingUtilities.isLeftMouseButton(e)) {
                    e.consume();
                    listener.onMissingActivated(cell.key(), cell.language());
                }
            }

            @Override
            public void mouseMoved(MouseEvent e) {
                table.setCursor(missingCellAt(e) != null ? Cursor.getPredefinedCursor(Cursor.HAND_CURSOR) : null);
            }
        };
        table.addMouseListener(mouse);
        table.addMouseMotionListener(mouse);
        scroll.setBorder(BorderFactory.createEmptyBorder());
        add(scroll, BorderLayout.CENTER);
    }

    private JComponent createToolbar() {
        search.putClientProperty(FlatClientProperties.PLACEHOLDER_TEXT, "Filter keys and translations");
        search.putClientProperty(FlatClientProperties.TEXT_FIELD_SHOW_CLEAR_BUTTON, true);
        search.getDocument().addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(DocumentEvent e) {
                updateFilter();
            }

            @Override
            public void removeUpdate(DocumentEvent e) {
                updateFilter();
            }

            @Override
            public void changedUpdate(DocumentEvent e) {
                updateFilter();
            }
        });
        onlyMissing.setToolTipText("Show only the keys some language has no translation for");
        onlyMissing.setFocusable(false);
        onlyMissing.putClientProperty(FlatClientProperties.BUTTON_TYPE, FlatClientProperties.BUTTON_TYPE_TOOLBAR_BUTTON);
        onlyMissing.addActionListener(_ -> updateFilter());
        summary.putClientProperty(FlatClientProperties.STYLE_CLASS, "small");
        notice.putClientProperty(FlatClientProperties.STYLE_CLASS, "small");
        notice.setForeground(UIManager.getColor("Actions.Yellow"));

        JPanel left = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        left.setOpaque(false);
        left.add(search);
        left.add(onlyMissing);
        left.add(summary);
        JPanel bar = new JPanel(new BorderLayout(8, 0));
        bar.add(left, BorderLayout.WEST);
        bar.add(notice, BorderLayout.CENTER);
        bar.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, 1, 0, UIManager.getColor("Component.borderColor")),
                BorderFactory.createEmptyBorder(4, 4, 4, 8)));
        return bar;
    }

    private void createModeSwitch() {
        modeSwitch.setOpaque(false);
        ButtonGroup group = new ButtonGroup();
        addModeButton(group, Mode.RAW, EditorModeIcons.text(), "Raw", "The file's JSON");
        addModeButton(group, Mode.TABLE, EditorModeIcons.table(), "Table",
                "Every language of the folder side by side");
        modeSwitch.setVisible(false);
    }

    private void addModeButton(ButtonGroup group, Mode mode, Icon icon, String label, String tooltip) {
        JToggleButton button = new JToggleButton(icon);
        button.getAccessibleContext().setAccessibleName(label);
        button.setToolTipText(tooltip);
        button.setFocusable(false);
        button.putClientProperty(FlatClientProperties.BUTTON_TYPE, FlatClientProperties.BUTTON_TYPE_TOOLBAR_BUTTON);
        button.putClientProperty(FlatClientProperties.STYLE_CLASS, "small");
        button.addActionListener(_ -> listener.onModeSelected(mode));
        group.add(button);
        modeButtons.put(mode, button);
        modeSwitch.add(button);
    }

    /** The Raw / Table switch, for the window to place in the editor tab's header. */
    public JComponent modeSwitch() {
        return modeSwitch;
    }

    /** Receives the mode to lay out; the window owns the editor area. */
    public void setLayoutHandler(Consumer<Mode> handler) {
        this.layoutHandler = handler;
    }

    @Override
    public void setListener(Listener listener) {
        this.listener = listener;
    }

    @Override
    public void setModeSwitch(boolean visible, String description) {
        modeSwitch.setVisible(visible);
        modeButtons.get(Mode.TABLE).setToolTipText(description == null
                ? "Every language of the folder side by side" : description);
    }

    @Override
    public void showMode(Mode mode) {
        modeButtons.get(mode).setSelected(true);
        layoutHandler.accept(mode);
    }

    @Override
    public void showTable(TranslationTable translations, String language) {
        if (table.isEditing()) {
            table.getCellEditor().cancelCellEditing();
        }
        Cell selected = selectedCell();
        Point position = scroll.getViewport().getViewPosition();
        boolean structure = !translations.languages().equals(model.translations.languages())
                || !Objects.equals(language, model.openLanguage);
        model.translations = translations;
        model.openLanguage = language;
        if (structure) {
            model.fireTableStructureChanged();
            sizeColumns();
        } else {
            model.fireTableDataChanged();
        }
        summary.setText(summaryOf(translations));
        if (selected != null) {
            select(selected);
        }
        scroll.getViewport().setViewPosition(position);
    }

    private static String summaryOf(TranslationTable translations) {
        int languages = translations.languages().size();
        int keys = translations.keys().size();
        int missing = translations.missingCount();
        return languages + (languages == 1 ? " language · " : " languages · ") + keys + (keys == 1 ? " key · " : " keys · ")
                + (missing == 0 ? "nothing missing" : missing + " missing");
    }

    private void sizeColumns() {
        for (int i = 0; i < table.getColumnCount(); i++) {
            TableColumn column = table.getColumnModel().getColumn(i);
            column.setPreferredWidth(i == 0 ? KEY_COLUMN_WIDTH : LANGUAGE_COLUMN_WIDTH);
            column.setMinWidth(80);
        }
    }

    @Override
    public void setNotice(String text) {
        notice.setText(text == null ? "" : text);
        notice.setToolTipText(text);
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
    public void applyTheme(Theme theme) {
        notice.setForeground(UIManager.getColor("Actions.Yellow"));
        table.repaint();
    }

    @Override
    public boolean requestFocusInWindow() {
        return table.requestFocusInWindow();
    }

    private void updateFilter() {
        String query = search.getText().strip().toLowerCase(Locale.ROOT);
        boolean missingOnly = onlyMissing.isSelected();
        if (query.isEmpty() && !missingOnly) {
            sorter.setRowFilter(null);
            return;
        }
        sorter.setRowFilter(new RowFilter<>() {
            @Override
            public boolean include(Entry<? extends Model, ? extends Integer> entry) {
                TranslationTable translations = model.translations;
                String key = translations.keys().get(entry.getIdentifier());
                if (missingOnly && !translations.hasMissing(key)) {
                    return false;
                }
                if (query.isEmpty() || key.toLowerCase(Locale.ROOT).contains(query)) {
                    return true;
                }
                return translations.languages().stream().map(language -> translations.value(key, language))
                        .anyMatch(value -> value != null && value.toLowerCase(Locale.ROOT).contains(query));
            }
        });
    }

    /** A table cell, by key and language. */
    private record Cell(String key, String language) {
    }

    /** The missing cell under a Ctrl+mouse event, or null. */
    private Cell missingCellAt(MouseEvent e) {
        if (!e.isControlDown() && !e.isMetaDown()) {
            return null;
        }
        Cell cell = cellAt(table.rowAtPoint(e.getPoint()), table.columnAtPoint(e.getPoint()));
        return cell != null && model.translations.isMissing(cell.key(), cell.language()) ? cell : null;
    }

    /** The cell at a view row and column, or null for the key column or outside the table. */
    private Cell cellAt(int viewRow, int viewColumn) {
        if (viewRow < 0 || viewColumn < 0) {
            return null;
        }
        int row = table.convertRowIndexToModel(viewRow);
        int column = table.convertColumnIndexToModel(viewColumn);
        return column < 1 ? null : new Cell(model.translations.keys().get(row), model.languageAt(column));
    }

    private Cell selectedCell() {
        int row = table.getSelectedRow();
        int column = table.getSelectedColumn();
        if (row < 0 || column < 0) {
            return null;
        }
        int modelColumn = table.convertColumnIndexToModel(column);
        String key = model.translations.keys().get(table.convertRowIndexToModel(row));
        return new Cell(key, modelColumn == 0 ? null : model.languageAt(modelColumn));
    }

    private void select(Cell cell) {
        int row = model.translations.keys().indexOf(cell.key());
        int column = cell.language() == null ? 0 : model.translations.languages().indexOf(cell.language()) + 1;
        if (row < 0) {
            return;
        }
        int viewRow = table.convertRowIndexToView(row);
        int viewColumn = table.convertColumnIndexToView(column);
        if (viewRow >= 0 && viewColumn >= 0) {
            table.changeSelection(viewRow, viewColumn, false, false);
        }
    }

    /** Column 0 is the key, then one column per language. */
    private final class Model extends AbstractTableModel {
        TranslationTable translations = TranslationTable.EMPTY;
        String openLanguage;

        String languageAt(int column) {
            return translations.languages().get(column - 1);
        }

        @Override
        public int getRowCount() {
            return translations.keys().size();
        }

        @Override
        public int getColumnCount() {
            return translations.languages().size() + 1;
        }

        @Override
        public String getColumnName(int column) {
            if (column == 0) {
                return "Key";
            }
            String language = languageAt(column);
            String name = language.equals(translations.defaultLanguage()) ? language + " (default)" : language;
            return language.equals(openLanguage) ? "<html><b>" + name + "</b></html>" : name;
        }

        @Override
        public Object getValueAt(int row, int column) {
            String key = translations.keys().get(row);
            if (column == 0) {
                return key;
            }
            String value = translations.value(key, languageAt(column));
            return value == null ? null : TranslationTable.toCell(value);
        }

        @Override
        public boolean isCellEditable(int row, int column) {
            return column > 0 && !translations.invalid().contains(languageAt(column));
        }

        @Override
        public void setValueAt(Object value, int row, int column) {
            String key = translations.keys().get(row);
            String language = languageAt(column);
            String text = TranslationTable.fromCell(value == null ? "" : value.toString());
            // After the editor is gone: the presenter answers with a new table.
            SwingUtilities.invokeLater(() -> listener.onValueEdited(key, language, text));
        }
    }

    /** Values in the editor font; missing translations tinted, with a hint, and their keys in red. */
    private final class CellRenderer extends DefaultTableCellRenderer {
        @Override
        public java.awt.Component getTableCellRendererComponent(JTable source, Object value, boolean isSelected,
                                                                boolean hasFocus, int row, int column) {
            // setBackground/setForeground stick to this renderer: start every cell from the table's colors.
            setBackground(null);
            setForeground(null);
            super.getTableCellRendererComponent(source, value, isSelected, hasFocus, row, column);
            int modelRow = source.convertRowIndexToModel(row);
            int modelColumn = source.convertColumnIndexToModel(column);
            TranslationTable translations = model.translations;
            String key = translations.keys().get(modelRow);
            Font font = EditorTheme.editorFont();
            setToolTipText(null);
            if (modelColumn == 0) {
                setFont(font);
                if (!isSelected && translations.hasMissing(key)) {
                    setForeground(UIManager.getColor("Actions.Red"));
                }
                setToolTipText(key);
                return this;
            }
            String language = model.languageAt(modelColumn);
            if (value != null) {
                setFont(font);
                setToolTipText(value.toString());
                return this;
            }
            setFont(font.deriveFont(Font.ITALIC));
            setText("missing");
            Color base = isSelected ? source.getSelectionBackground() : source.getBackground();
            setBackground(blend(base, UIManager.getColor("Actions.Red"), isSelected ? 0.35f : 0.22f));
            setForeground(isSelected ? source.getSelectionForeground() : UIManager.getColor("Label.disabledForeground"));
            setToolTipText(translations.fillFor(key, language)
                    .map(fill -> "Missing. Ctrl+click to add the " + fill.language() + " value")
                    .orElse("Missing"));
            return this;
        }

        private static Color blend(Color base, Color tint, float amount) {
            if (tint == null) {
                tint = Color.RED;
            }
            return new Color(Math.round(base.getRed() + (tint.getRed() - base.getRed()) * amount),
                    Math.round(base.getGreen() + (tint.getGreen() - base.getGreen()) * amount),
                    Math.round(base.getBlue() + (tint.getBlue() - base.getBlue()) * amount));
        }
    }

    /** Fills the viewport while the columns fit, and scrolls sideways once there are too many languages. */
    private static final class FittingTable extends JTable {
        FittingTable(Model model) {
            super(model);
        }

        @Override
        public boolean getScrollableTracksViewportWidth() {
            return getPreferredSize().width < getParent().getWidth();
        }

        @Override
        public Dimension getPreferredScrollableViewportSize() {
            return getPreferredSize();
        }

        @Override
        public boolean editCellAt(int row, int column, EventObject event) {
            // A Ctrl+click on a missing cell asks to fill it; it does not start editing.
            if (event instanceof MouseEvent mouse && (mouse.isControlDown() || mouse.isMetaDown())) {
                return false;
            }
            return super.editCellAt(row, column, event);
        }
    }
}
