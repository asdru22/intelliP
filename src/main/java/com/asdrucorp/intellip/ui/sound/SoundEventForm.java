package com.asdrucorp.intellip.ui.sound;

import com.asdrucorp.intellip.language.sounds.SoundEntry;
import com.asdrucorp.intellip.language.sounds.SoundEvent;
import com.asdrucorp.intellip.presenter.SoundsView;
import com.asdrucorp.intellip.ui.editor.EditorTheme;
import com.formdev.flatlaf.FlatClientProperties;

import javax.swing.BorderFactory;
import javax.swing.DefaultCellEditor;
import javax.swing.Icon;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.ListSelectionModel;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.TableColumn;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Cursor;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;

/**
 * The form of one sound event: name, whether it replaces lower packs' sounds, subtitle (completed from translation keys,
 * with its translation's state), and its sounds as a table of their settings, each playable. Used for the selected event
 * of the structured view, where every finished edit is reported, and in the + dialog, where every keystroke is.
 */
final class SoundEventForm extends JPanel {

    /** What the form asks of whoever holds it. */
    interface Actions {
        /** The event in the form changed. */
        void changed();

        /** The user wants to pick sounds to add ({@link SoundEventForm#addSounds(List)} adds them). */
        void addSounds();

        /** Play {@code sound}, or stop it if it is the one playing. */
        void preview(SoundEntry sound);

        /** Open or add the translation of the subtitle {@code key}. */
        void translation(String key);
    }

    private static final String[] COLUMNS = {"", "Sound", "Type", "Volume", "Pitch", "Weight", "Stream", "Preload",
            "Distance"};
    private static final String[] DEFAULTS = {"", "", "", "1", "1", "1", "", "", "16"};
    private static final String[] TOOLTIPS = {"Play", "A file below assets/<namespace>/sounds/ without .ogg, or an event",
            "File: an .ogg file. Event: another sound event, which plays one of its own sounds",
            "0 to 1 (default 1)", "Pitch (default 1)", "How likely it is picked among the event's sounds (default 1)",
            "Streamed from disk: for long sounds such as music (default off)",
            "Loaded with the resource pack instead of on first play (default off)",
            "How far away it is heard, in blocks (default 16)"};

    private final boolean live;
    private final Actions actions;
    private final SuggestField name = new SuggestField(28);
    private final JLabel nameProblem = new JLabel();
    private final JCheckBox replace = new JCheckBox("Replace the sounds lower resource packs define for this event");
    private final SuggestField subtitle = new SuggestField(28);
    private final JLabel subtitleState = new JLabel();
    private final JButton translation = new JButton();
    private final SoundsModel model = new SoundsModel();
    private final JTable table = new JTable(model);
    private final JButton add = new JButton("Add Sounds…", SoundIcons.add());
    private final JButton remove = new JButton(SoundIcons.remove());
    private final JButton up = new JButton("↑");
    private final JButton down = new JButton("↓");

    private SoundsView.Suggestions suggestions = SoundsView.Suggestions.EMPTY;
    private SoundEntry previewing;
    private boolean editable = true;
    /** Set while the form is filled from outside, so no change is reported. */
    private boolean filling;

    /**
     * @param live whether every keystroke counts as a change (the + dialog's preview); else only finished edits (Enter,
     *             leaving a field, a cell edit, a click)
     */
    SoundEventForm(boolean live, Actions actions) {
        super(new GridBagLayout());
        this.live = live;
        this.actions = actions;
        setBorder(BorderFactory.createEmptyBorder(12, 14, 12, 14));

        name.putClientProperty(FlatClientProperties.PLACEHOLDER_TEXT, "entity.demo.roar");
        name.setToolTipText("The event's name: what /playsound and other packs call it, after the namespace");
        nameProblem.setForeground(UIManager.getColor("Actions.Red"));
        nameProblem.putClientProperty(FlatClientProperties.STYLE_CLASS, "small");
        subtitle.putClientProperty(FlatClientProperties.PLACEHOLDER_TEXT, "No subtitle");
        subtitle.setToolTipText("Translation key of the subtitle shown when the sound plays (Ctrl+Space lists them)");
        subtitleState.putClientProperty(FlatClientProperties.STYLE_CLASS, "small");
        replace.setToolTipText("\"replace\": true. Without it, the sounds are added to those of the same event in"
                + " resource packs below this one (and the game's)");
        translation.setFocusable(false);
        translation.addActionListener(_ -> actions.translation(subtitle.getText().strip()));

        GridBagConstraints c = new GridBagConstraints();
        c.insets = new Insets(3, 0, 3, 8);
        c.anchor = GridBagConstraints.WEST;
        c.gridy = 0;
        add(label("Name"), c);
        c.gridx = 1;
        c.weightx = 1;
        c.fill = GridBagConstraints.HORIZONTAL;
        add(name, c);
        c.gridy++;
        c.gridx = 1;
        add(nameProblem, c);
        c.gridy++;
        add(replace, c);
        c.gridy++;
        c.gridx = 0;
        c.weightx = 0;
        c.fill = GridBagConstraints.NONE;
        add(label("Subtitle"), c);
        c.gridx = 1;
        c.weightx = 1;
        c.fill = GridBagConstraints.HORIZONTAL;
        JPanel subtitleRow = new JPanel(new BorderLayout(6, 0));
        subtitleRow.setOpaque(false);
        subtitleRow.add(subtitle, BorderLayout.CENTER);
        subtitleRow.add(translation, BorderLayout.EAST);
        add(subtitleRow, c);
        c.gridy++;
        add(subtitleState, c);

        c.gridy++;
        c.gridx = 0;
        c.gridwidth = 2;
        c.insets = new Insets(12, 0, 4, 0);
        add(soundsHeader(), c);
        c.gridy++;
        c.weighty = 1;
        c.fill = GridBagConstraints.BOTH;
        c.insets = new Insets(0, 0, 0, 0);
        JScrollPane scroll = new JScrollPane(table);
        add(scroll, c);

        setUpTable();
        listen();
        updateButtons();
        updateSubtitleState();
    }

    private static JLabel label(String text) {
        JLabel label = new JLabel(text + ":");
        label.setHorizontalAlignment(SwingConstants.RIGHT);
        return label;
    }

    private JPanel soundsHeader() {
        JLabel title = new JLabel("Sounds");
        title.putClientProperty(FlatClientProperties.STYLE_CLASS, "h4");
        JLabel hint = new JLabel("one is picked at random by weight each time the event plays");
        hint.putClientProperty(FlatClientProperties.STYLE_CLASS, "small");
        hint.setForeground(UIManager.getColor("Label.disabledForeground"));
        add.setToolTipText("Pick sound files and events from the project and the game");
        add.addActionListener(_ -> actions.addSounds());
        remove.setToolTipText("Remove the selected sounds");
        remove.addActionListener(_ -> removeSelected());
        up.setToolTipText("Move up");
        up.addActionListener(_ -> moveSelected(-1));
        down.setToolTipText("Move down");
        down.addActionListener(_ -> moveSelected(1));
        for (JButton button : List.of(remove, up, down)) {
            button.setFocusable(false);
            button.putClientProperty(FlatClientProperties.BUTTON_TYPE, FlatClientProperties.BUTTON_TYPE_TOOLBAR_BUTTON);
        }
        JPanel left = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        left.setOpaque(false);
        left.add(title);
        left.add(hint);
        JPanel right = new JPanel(new FlowLayout(FlowLayout.RIGHT, 2, 0));
        right.setOpaque(false);
        right.add(add);
        right.add(remove);
        right.add(up);
        right.add(down);
        JPanel header = new JPanel(new BorderLayout());
        header.setOpaque(false);
        header.add(left, BorderLayout.WEST);
        header.add(right, BorderLayout.EAST);
        return header;
    }

    private void setUpTable() {
        table.setFillsViewportHeight(true);
        table.setRowHeight(table.getFontMetrics(EditorTheme.editorFont()).getHeight() + 8);
        table.getTableHeader().setReorderingAllowed(false);
        table.setSelectionMode(ListSelectionModel.MULTIPLE_INTERVAL_SELECTION);
        table.putClientProperty("terminateEditOnFocusLost", true);
        table.putClientProperty(FlatClientProperties.STYLE, "showHorizontalLines: true");
        table.setDefaultRenderer(Object.class, new CellRenderer());
        JTextField field = new JTextField();
        field.setFont(EditorTheme.editorFont());
        field.setBorder(BorderFactory.createEmptyBorder(0, 4, 0, 4));
        DefaultCellEditor text = new DefaultCellEditor(field);
        text.setClickCountToStart(2);
        table.setDefaultEditor(Object.class, text);
        int[] widths = {28, 300, 70, 64, 56, 60, 60, 64, 70};
        for (int i = 0; i < COLUMNS.length; i++) {
            TableColumn column = table.getColumnModel().getColumn(i);
            column.setPreferredWidth(widths[i]);
            if (i != 1) {
                column.setMaxWidth(i == 0 ? 28 : 110);
            }
        }
        table.getColumnModel().getColumn(2).setCellEditor(new DefaultCellEditor(new JComboBox<>(new String[]{"File", "Event"})));
        table.getColumnModel().getColumn(6).setCellRenderer(table.getDefaultRenderer(Boolean.class));
        table.getColumnModel().getColumn(7).setCellRenderer(table.getDefaultRenderer(Boolean.class));
        table.getColumnModel().getColumn(6).setCellEditor(table.getDefaultEditor(Boolean.class));
        table.getColumnModel().getColumn(7).setCellEditor(table.getDefaultEditor(Boolean.class));
        MouseAdapter mouse = new MouseAdapter() {
            @Override
            public void mousePressed(MouseEvent e) {
                int row = table.rowAtPoint(e.getPoint());
                if (row >= 0 && table.columnAtPoint(e.getPoint()) == 0 && SwingUtilities.isLeftMouseButton(e)) {
                    actions.preview(model.sounds.get(row));
                }
            }

            @Override
            public void mouseMoved(MouseEvent e) {
                boolean play = table.columnAtPoint(e.getPoint()) == 0 && table.rowAtPoint(e.getPoint()) >= 0;
                table.setCursor(play ? Cursor.getPredefinedCursor(Cursor.HAND_CURSOR) : null);
            }
        };
        table.addMouseListener(mouse);
        table.addMouseMotionListener(mouse);
        table.getSelectionModel().addListSelectionListener(_ -> updateButtons());
        table.getTableHeader().setToolTipText(null);
        table.getTableHeader().addMouseMotionListener(new MouseAdapter() {
            @Override
            public void mouseMoved(MouseEvent e) {
                int column = table.columnAtPoint(e.getPoint());
                table.getTableHeader().setToolTipText(column < 0 ? null : TOOLTIPS[column]);
            }
        });
    }

    private void listen() {
        name.setOnAccept(this::fieldChanged);
        subtitle.setOnAccept(this::fieldChanged);
        FocusAdapter leave = new FocusAdapter() {
            @Override
            public void focusLost(FocusEvent e) {
                if (!e.isTemporary()) {
                    fieldChanged();
                }
            }
        };
        name.addFocusListener(leave);
        subtitle.addFocusListener(leave);
        DocumentListener typing = new DocumentListener() {
            @Override
            public void insertUpdate(DocumentEvent e) {
                typed();
            }

            @Override
            public void removeUpdate(DocumentEvent e) {
                typed();
            }

            @Override
            public void changedUpdate(DocumentEvent e) {
            }
        };
        name.getDocument().addDocumentListener(typing);
        subtitle.getDocument().addDocumentListener(typing);
        replace.addActionListener(_ -> report());
    }

    private void typed() {
        updateSubtitleState();
        if (live) {
            report();
        }
    }

    private void fieldChanged() {
        if (!live) {
            report();
        }
    }

    private void report() {
        if (!filling && editable) {
            actions.changed();
        }
    }

    /** Shows {@code event}; reports nothing. */
    void setEvent(SoundEvent event) {
        if (table.isEditing()) {
            table.getCellEditor().cancelCellEditing();
        }
        filling = true;
        try {
            if (!name.getText().equals(event.name())) {
                name.setTextQuietly(event.name());
            }
            replace.setSelected(event.replace());
            String key = event.subtitle() == null ? "" : event.subtitle();
            if (!subtitle.getText().equals(key)) {
                subtitle.setTextQuietly(key);
            }
            int[] selected = table.getSelectedRows();
            model.sounds = new ArrayList<>(event.sounds());
            model.fireTableDataChanged();
            for (int row : selected) {
                if (row < model.sounds.size()) {
                    table.addRowSelectionInterval(row, row);
                }
            }
        } finally {
            filling = false;
        }
        updateSubtitleState();
        updateButtons();
    }

    /** The event as the form shows it now. */
    SoundEvent event() {
        return new SoundEvent(name.getText().strip(), replace.isSelected(), subtitle.getText().strip(),
                List.copyOf(model.sounds));
    }

    /** Appends {@code sounds} (those not in the list yet) and reports the change. */
    void addSounds(List<SoundEntry> sounds) {
        Set<String> present = new LinkedHashSet<>();
        model.sounds.forEach(sound -> present.add(sound.event() + sound.name()));
        int first = model.sounds.size();
        for (SoundEntry sound : sounds) {
            if (present.add(sound.event() + sound.name())) {
                model.sounds.add(sound);
            }
        }
        if (model.sounds.size() > first) {
            model.fireTableRowsInserted(first, model.sounds.size() - 1);
            report();
        }
    }

    void setSuggestions(SoundsView.Suggestions suggestions, String subtitleSuggestion) {
        this.suggestions = suggestions;
        name.setWords(suggestions.eventNames());
        List<String> keys = new ArrayList<>();
        if (subtitleSuggestion != null) {
            keys.add(subtitleSuggestion);
        }
        keys.addAll(suggestions.projectTranslations());
        keys.addAll(suggestions.vanillaTranslations());
        subtitle.setWords(List.copyOf(new LinkedHashSet<>(keys)));
        updateSubtitleState();
    }

    void setEditable(boolean editable) {
        this.editable = editable;
        name.setEditable(editable);
        subtitle.setEditable(editable);
        replace.setEnabled(editable);
        add.setEnabled(editable);
        updateButtons();
    }

    void setPreviewing(SoundEntry sound) {
        previewing = sound;
        table.repaint();
    }

    void setNameProblem(String problem) {
        nameProblem.setText(problem == null ? "" : problem);
        nameProblem.setVisible(problem != null);
    }

    /** Whether the translation button shows (the + dialog leaves it out: it would leave the dialog). */
    void setTranslationButtonAllowed(boolean allowed) {
        translation.putClientProperty("allowed", allowed);
        updateSubtitleState();
    }

    void focusName() {
        name.requestFocusInWindow();
    }

    String nameText() {
        return name.getText().strip();
    }

    private void updateSubtitleState() {
        String key = subtitle.getText().strip();
        boolean allowed = !Boolean.FALSE.equals(translation.getClientProperty("allowed"));
        String state;
        String button = null;
        Color color = UIManager.getColor("Label.disabledForeground");
        if (key.isEmpty()) {
            state = "No subtitle: the game shows none for this sound";
        } else if (suggestions.projectTranslations().contains(key)) {
            state = "Translated by the project's resource packs";
            button = "Open Translation";
        } else if (suggestions.vanillaTranslations().contains(key)) {
            state = "One of the game's own subtitles";
        } else {
            state = "No translation yet: the game would show the key itself";
            button = "Add Translation…";
            color = UIManager.getColor("Actions.Yellow");
        }
        subtitleState.setText(state);
        subtitleState.setForeground(color);
        translation.setVisible(allowed && button != null);
        if (button != null) {
            translation.setText(button);
        }
    }

    private void updateButtons() {
        int[] rows = table.getSelectedRows();
        remove.setEnabled(editable && rows.length > 0);
        up.setEnabled(editable && rows.length == 1 && rows[0] > 0);
        down.setEnabled(editable && rows.length == 1 && rows[0] < model.sounds.size() - 1);
    }

    private void removeSelected() {
        int[] rows = table.getSelectedRows();
        for (int i = rows.length - 1; i >= 0; i--) {
            model.sounds.remove(rows[i]);
        }
        model.fireTableDataChanged();
        report();
    }

    private void moveSelected(int step) {
        int row = table.getSelectedRow();
        int target = row + step;
        if (row < 0 || target < 0 || target >= model.sounds.size()) {
            return;
        }
        SoundEntry moved = model.sounds.remove(row);
        model.sounds.add(target, moved);
        model.fireTableDataChanged();
        table.setRowSelectionInterval(target, target);
        report();
    }

    private void edited(int row, SoundEntry entry) {
        if (!entry.equals(model.sounds.get(row))) {
            model.sounds.set(row, entry);
            model.fireTableRowsUpdated(row, row);
            if (live) {
                report();
            } else {
                // After the cell editor is gone: the presenter answers with the event as written.
                SwingUtilities.invokeLater(this::report);
            }
        }
    }

    private final class SoundsModel extends AbstractTableModel {
        List<SoundEntry> sounds = new ArrayList<>();

        @Override
        public int getRowCount() {
            return sounds.size();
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
        public Class<?> getColumnClass(int column) {
            return column == 6 || column == 7 ? Boolean.class : Object.class;
        }

        @Override
        public boolean isCellEditable(int row, int column) {
            return editable && column > 0;
        }

        @Override
        public Object getValueAt(int row, int column) {
            SoundEntry sound = sounds.get(row);
            return switch (column) {
                case 1 -> sound.name();
                case 2 -> sound.event() ? "Event" : "File";
                case 3 -> number(sound.volume());
                case 4 -> number(sound.pitch());
                case 5 -> sound.weight() == null ? null : sound.weight().toString();
                case 6 -> Boolean.TRUE.equals(sound.stream());
                case 7 -> Boolean.TRUE.equals(sound.preload());
                case 8 -> sound.attenuationDistance() == null ? null : sound.attenuationDistance().toString();
                default -> null;
            };
        }

        private static String number(Double value) {
            if (value == null) {
                return null;
            }
            return new BigDecimal(Double.toString(value)).stripTrailingZeros().toPlainString();
        }

        @Override
        public void setValueAt(Object value, int row, int column) {
            SoundEntry sound = sounds.get(row);
            String text = value == null ? "" : value.toString().strip();
            SoundEntry changed = switch (column) {
                case 1 -> text.isEmpty() ? sound : sound.withName(text);
                case 2 -> sound.withEvent(text.equals("Event"));
                case 3 -> text.isEmpty() ? sound.withVolume(null)
                        : parse(text, Double::parseDouble).map(sound::withVolume).orElse(sound);
                case 4 -> text.isEmpty() ? sound.withPitch(null)
                        : parse(text, Double::parseDouble).map(sound::withPitch).orElse(sound);
                case 5 -> text.isEmpty() ? sound.withWeight(null)
                        : parse(text, Integer::parseInt).map(sound::withWeight).orElse(sound);
                case 6 -> sound.withStream(Boolean.TRUE.equals(value) ? Boolean.TRUE : null);
                case 7 -> sound.withPreload(Boolean.TRUE.equals(value) ? Boolean.TRUE : null);
                case 8 -> text.isEmpty() ? sound.withAttenuationDistance(null)
                        : parse(text, Integer::parseInt).map(sound::withAttenuationDistance).orElse(sound);
                default -> sound;
            };
            edited(row, changed);
        }

        /** Text that is no number changes nothing (empty text, the game's default, is handled before). */
        private static <T> Optional<T> parse(String text, Function<String, T> parser) {
            try {
                return Optional.of(parser.apply(text));
            } catch (NumberFormatException e) {
                return Optional.empty();
            }
        }
    }

    /** Names in the editor font with a file or event icon; defaults greyed; the play column a play or stop button. */
    private final class CellRenderer extends DefaultTableCellRenderer {
        @Override
        public Component getTableCellRendererComponent(JTable source, Object value, boolean isSelected, boolean hasFocus,
                                                       int row, int column) {
            setForeground(null);
            super.getTableCellRendererComponent(source, value, isSelected, hasFocus, row, column);
            SoundEntry sound = model.sounds.get(row);
            setIcon(null);
            setHorizontalAlignment(column == 1 ? LEFT : CENTER);
            setFont(column == 1 ? EditorTheme.editorFont() : source.getFont());
            setToolTipText(null);
            if (column == 0) {
                boolean playing = Objects.equals(previewing, sound);
                setIcon(playing ? SoundIcons.stop() : SoundIcons.play());
                setText("");
                setToolTipText(playing ? "Stop" : "Play");
            } else if (column == 1) {
                Icon icon = sound.event() ? SoundIcons.event() : SoundIcons.file();
                setIcon(icon);
                setToolTipText(sound.name());
            } else if (value == null && !DEFAULTS[column].isEmpty()) {
                setText(DEFAULTS[column]);
                setFont(source.getFont().deriveFont(Font.ITALIC));
                if (!isSelected) {
                    setForeground(UIManager.getColor("Label.disabledForeground"));
                }
                setToolTipText("Default: " + DEFAULTS[column]);
            }
            return this;
        }
    }
}
