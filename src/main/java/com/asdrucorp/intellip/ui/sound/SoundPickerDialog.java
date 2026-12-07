package com.asdrucorp.intellip.ui.sound;

import com.asdrucorp.intellip.language.sounds.SoundEntry;
import com.asdrucorp.intellip.presenter.SoundsView.SoundChoice;
import com.asdrucorp.intellip.presenter.SoundsView.SoundChoice.Source;
import com.asdrucorp.intellip.ui.editor.EditorTheme;
import com.formdev.flatlaf.FlatClientProperties;

import javax.swing.AbstractAction;
import javax.swing.BorderFactory;
import javax.swing.DefaultListModel;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextField;
import javax.swing.JToggleButton;
import javax.swing.KeyStroke;
import javax.swing.ListCellRenderer;
import javax.swing.ListSelectionModel;
import javax.swing.UIManager;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Window;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;

/**
 * Picks sounds for an event: the project's files and events and the game's, filtered by words and by where they come
 * from. Each can be played first (Play, Space, or on selecting with "Play on select"); double-click or Add takes the
 * selected ones. Choices may arrive while it is open ({@link #setChoices}).
 */
final class SoundPickerDialog extends JDialog {

    private static final int MAX_SHOWN = 2000;
    private static boolean playOnSelect;

    private final DefaultListModel<SoundChoice> shown = new DefaultListModel<>();
    private final JList<SoundChoice> list = new JList<>(shown);
    private final JTextField filter = new JTextField(30);
    private final Map<Source, JToggleButton> sources = new EnumMap<>(Source.class);
    private final JLabel status = new JLabel();
    private final JButton play = new JButton("Play", SoundIcons.play());
    private final JButton add = new JButton("Add");
    private final JCheckBox autoplay = new JCheckBox("Play on select", playOnSelect);
    private final Consumer<SoundEntry> preview;
    private final Runnable stop;
    private List<SoundChoice> choices = List.of();
    private SoundEntry previewing;
    private List<SoundChoice> picked = List.of();

    SoundPickerDialog(Window owner, Consumer<SoundEntry> preview, Runnable stop) {
        super(owner, "Add Sounds", ModalityType.APPLICATION_MODAL);
        this.preview = preview;
        this.stop = stop;
        JPanel content = new JPanel(new BorderLayout(0, 8));
        content.setBorder(BorderFactory.createEmptyBorder(10, 10, 10, 10));
        content.add(top(), BorderLayout.NORTH);

        list.setFont(EditorTheme.editorFont());
        list.setSelectionMode(ListSelectionModel.MULTIPLE_INTERVAL_SELECTION);
        list.setCellRenderer(new Renderer());
        list.setFixedCellHeight(list.getFontMetrics(EditorTheme.editorFont()).getHeight() + 8);
        list.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() == 2 && list.locationToIndex(e.getPoint()) >= 0) {
                    accept();
                }
            }
        });
        list.addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting()) {
                updateButtons();
                if (autoplay.isSelected() && list.getSelectedValuesList().size() == 1) {
                    playSelected(false);
                }
            }
        });
        list.getInputMap().put(KeyStroke.getKeyStroke(KeyEvent.VK_SPACE, 0), "play");
        list.getActionMap().put("play", action(() -> playSelected(true)));
        JScrollPane scroll = new JScrollPane(list);
        scroll.setPreferredSize(new Dimension(720, 420));
        content.add(scroll, BorderLayout.CENTER);
        content.add(bottom(), BorderLayout.SOUTH);
        setContentPane(content);

        getRootPane().setDefaultButton(add);
        getRootPane().registerKeyboardAction(_ -> dispose(), KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0),
                JComponent.WHEN_IN_FOCUSED_WINDOW);
        // Down from the filter goes into the list, as in JetBrains' choosers.
        filter.getInputMap().put(KeyStroke.getKeyStroke(KeyEvent.VK_DOWN, 0), "into-list");
        filter.getActionMap().put("into-list", action(() -> {
            if (!shown.isEmpty()) {
                list.requestFocusInWindow();
                if (list.isSelectionEmpty()) {
                    list.setSelectedIndex(0);
                }
            }
        }));
        pack();
        setLocationRelativeTo(owner);
    }

    private static AbstractAction action(Runnable runnable) {
        return new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                runnable.run();
            }
        };
    }

    private JComponent top() {
        filter.putClientProperty(FlatClientProperties.PLACEHOLDER_TEXT, "Filter: words of the name, e.g. zombie say");
        filter.putClientProperty(FlatClientProperties.TEXT_FIELD_SHOW_CLEAR_BUTTON, true);
        filter.getDocument().addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(DocumentEvent e) {
                refilter();
            }

            @Override
            public void removeUpdate(DocumentEvent e) {
                refilter();
            }

            @Override
            public void changedUpdate(DocumentEvent e) {
            }
        });
        JPanel toggles = new JPanel(new FlowLayout(FlowLayout.LEFT, 2, 0));
        toggles.setOpaque(false);
        for (Source source : Source.values()) {
            JToggleButton toggle = new JToggleButton(source.label() + "s", source.event() ? SoundIcons.event()
                    : SoundIcons.file(), true);
            toggle.setFocusable(false);
            toggle.putClientProperty(FlatClientProperties.BUTTON_TYPE, FlatClientProperties.BUTTON_TYPE_TOOLBAR_BUTTON);
            toggle.addActionListener(_ -> refilter());
            sources.put(source, toggle);
            toggles.add(toggle);
        }
        JPanel top = new JPanel(new BorderLayout(0, 6));
        top.add(filter, BorderLayout.NORTH);
        top.add(toggles, BorderLayout.CENTER);
        return top;
    }

    private JComponent bottom() {
        status.putClientProperty(FlatClientProperties.STYLE_CLASS, "small");
        status.setForeground(UIManager.getColor("Label.disabledForeground"));
        play.addActionListener(_ -> playSelected(true));
        play.setToolTipText("Play the selected sound (Space); an event plays one of its sounds");
        autoplay.addActionListener(_ -> playOnSelect = autoplay.isSelected());
        add.addActionListener(_ -> accept());
        JButton cancel = new JButton("Cancel");
        cancel.addActionListener(_ -> dispose());
        JPanel left = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        left.add(play);
        left.add(autoplay);
        left.add(status);
        JPanel right = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        right.add(add);
        right.add(cancel);
        JPanel bottom = new JPanel(new BorderLayout());
        bottom.add(left, BorderLayout.WEST);
        bottom.add(right, BorderLayout.EAST);
        return bottom;
    }

    /** What to offer; {@code loading} non-null says what is still being read. Keeps the filter and selection. */
    void setChoices(List<SoundChoice> newChoices, String loading) {
        choices = List.copyOf(newChoices);
        status.setText(loading == null ? "" : loading);
        status.setToolTipText(loading);
        refilter();
    }

    void setPreviewing(SoundEntry sound) {
        previewing = sound;
        play.setText(sound != null ? "Stop" : "Play");
        play.setIcon(sound != null ? SoundIcons.stop() : SoundIcons.play());
        list.repaint();
    }

    /** Shows the dialog and waits; the sounds picked, empty when cancelled. */
    List<SoundChoice> pick() {
        filter.requestFocusInWindow();
        setVisible(true);
        stop.run();
        return picked;
    }

    private void accept() {
        picked = list.getSelectedValuesList();
        if (!picked.isEmpty()) {
            dispose();
        }
    }

    private void playSelected(boolean toggle) {
        SoundChoice choice = list.getSelectedValue();
        if (choice == null) {
            return;
        }
        if (toggle && previewing != null) {
            stop.run();
            if (Objects.equals(previewing, choice.entry())) {
                return;
            }
        }
        preview.accept(choice.entry());
    }

    private void updateButtons() {
        int count = list.getSelectedIndices().length;
        add.setEnabled(count > 0);
        add.setText(count > 1 ? "Add " + count : "Add");
        play.setEnabled(count == 1 || previewing != null);
    }

    private void refilter() {
        List<SoundChoice> selected = list.getSelectedValuesList();
        String[] words = filter.getText().strip().toLowerCase(Locale.ROOT).split("\\s+");
        List<SoundChoice> matches = new ArrayList<>();
        int total = 0;
        for (SoundChoice choice : choices) {
            if (!sources.get(choice.source()).isSelected()) {
                continue;
            }
            String haystack = (choice.name() + " " + choice.detail()).toLowerCase(Locale.ROOT);
            boolean all = true;
            for (String word : words) {
                if (!word.isEmpty() && !haystack.contains(word)) {
                    all = false;
                    break;
                }
            }
            if (all) {
                total++;
                if (matches.size() < MAX_SHOWN) {
                    matches.add(choice);
                }
            }
        }
        shown.clear();
        shown.addAll(matches);
        for (SoundChoice choice : selected) {
            int index = matches.indexOf(choice);
            if (index >= 0) {
                list.addSelectionInterval(index, index);
            }
        }
        String count = total > MAX_SHOWN ? MAX_SHOWN + " of " + total + " shown: type to narrow down" : total + " sounds";
        if (status.getToolTipText() == null) {
            status.setText(count);
        }
        updateButtons();
    }

    /** Icon by kind, name, and where it comes from (with a subtitle or pack) greyed on the right. */
    private final class Renderer implements ListCellRenderer<SoundChoice> {
        private final JLabel name = new JLabel();
        private final JLabel detail = new JLabel();
        private final JPanel row = new JPanel(new BorderLayout(8, 0));

        Renderer() {
            row.setBorder(BorderFactory.createEmptyBorder(0, 6, 0, 8));
            row.add(name, BorderLayout.CENTER);
            row.add(detail, BorderLayout.EAST);
            detail.putClientProperty(FlatClientProperties.STYLE_CLASS, "small");
        }

        @Override
        public Component getListCellRendererComponent(JList<? extends SoundChoice> source, SoundChoice value, int index,
                                                      boolean isSelected, boolean cellHasFocus) {
            boolean playing = previewing != null && previewing.equals(value.entry());
            name.setIcon(playing ? SoundIcons.stop() : value.source().event() ? SoundIcons.event() : SoundIcons.file());
            name.setText(value.name());
            name.setFont(EditorTheme.editorFont());
            detail.setText(value.detail().isEmpty() ? value.source().label()
                    : value.source().label() + " · " + value.detail());
            row.setBackground(isSelected ? source.getSelectionBackground() : source.getBackground());
            name.setForeground(isSelected ? source.getSelectionForeground() : source.getForeground());
            detail.setForeground(isSelected ? source.getSelectionForeground()
                    : UIManager.getColor("Label.disabledForeground"));
            return row;
        }
    }
}
