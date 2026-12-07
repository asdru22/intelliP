package com.asdrucorp.intellip.ui.sound;

import com.asdrucorp.intellip.language.sounds.SoundEntry;
import com.asdrucorp.intellip.language.sounds.SoundEvent;
import com.asdrucorp.intellip.language.sounds.SoundsDocument;
import com.asdrucorp.intellip.presenter.SoundsView;
import com.asdrucorp.intellip.presenter.Theme;
import com.asdrucorp.intellip.ui.editor.EditorModeIcons;
import com.asdrucorp.intellip.ui.editor.EditorTheme;
import com.formdev.flatlaf.FlatClientProperties;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Component;

import javax.swing.AbstractAction;
import javax.swing.BorderFactory;
import javax.swing.BoxLayout;
import javax.swing.ButtonGroup;
import javax.swing.DefaultListModel;
import javax.swing.Icon;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.JToggleButton;
import javax.swing.KeyStroke;
import javax.swing.ListCellRenderer;
import javax.swing.ListSelectionModel;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Dialog;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.Window;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;

/**
 * The structured view of a {@code sounds.json}, shown instead of the editor in Structured mode. Passive: it lists the
 * events it is given (filtering is presentation and stays here), shows the selected one in a {@link SoundEventForm},
 * builds new ones in a dialog behind the + button, and reports every finished edit as a whole event. Its Raw / Structured
 * switch sits in the editor tab's header.
 */
@Component
@Lazy
public final class SoundsPanel extends JPanel implements SoundsView {

    private static final String FORM_CARD = "form";
    private static final String EMPTY_CARD = "empty";
    private static final String NONE_CARD = "none";

    private final JPanel modeSwitch = new JPanel(new FlowLayout(FlowLayout.RIGHT, 2, 0));
    private final Map<Mode, JToggleButton> modeButtons = new EnumMap<>(Mode.class);
    private final DefaultListModel<SoundEvent> shown = new DefaultListModel<>();
    private final JList<SoundEvent> list = new JList<>(shown);
    private final JTextField filter = new JTextField(16);
    private final JLabel summary = new JLabel();
    private final JLabel notice = new JLabel();
    private final JButton newEvent = new JButton("New Sound Event", SoundIcons.add());
    private final CardLayout detailCards = new CardLayout();
    private final JPanel detail = new JPanel(detailCards);
    private final JLabel detailTitle = new JLabel();
    private final JButton deleteEvent = new JButton("Delete");
    private final JButton showRaw = new JButton("Show in JSON");
    private final SoundEventForm form;

    private Listener listener = new Listener() {
        @Override
        public void onModeSelected(Mode mode) {
        }

        @Override
        public String nameProblem(String name, String original) {
            return null;
        }

        @Override
        public void onEventCreated(SoundEvent event) {
        }

        @Override
        public void onEventChanged(String original, SoundEvent event) {
        }

        @Override
        public void onEventDeleted(String name) {
        }

        @Override
        public void onPreview(SoundEntry sound) {
        }

        @Override
        public void onStopPreview() {
        }

        @Override
        public void onTranslationRequested(String key) {
        }

        @Override
        public void onShowInRaw(String name) {
        }
    };
    private Consumer<Mode> layoutHandler = mode -> { };
    private List<SoundEvent> events = List.of();
    private boolean editable = true;
    private Suggestions suggestions = Suggestions.EMPTY;
    private List<SoundChoice> choices = List.of();
    private String choicesStatus = "Reading the game's sounds…";
    private SoundEntry previewing;
    /** The event the form shows, by name; null when none is selected. */
    private String selected;
    /** Set while the list is refilled, so selection changes are not the user's. */
    private boolean filling;
    /** The open picker, which hears about new choices and previews; null when closed. */
    private SoundPickerDialog picker;
    /** The open + dialog's form, which hears about previews; null when closed. */
    private SoundEventForm building;

    public SoundsPanel() {
        super(new BorderLayout());
        createModeSwitch();
        form = new SoundEventForm(false, new SoundEventForm.Actions() {
            @Override
            public void changed() {
                if (selected != null) {
                    listener.onEventChanged(selected, form.event());
                }
            }

            @Override
            public void addSounds() {
                List<SoundEntry> picked = pickSounds();
                if (!picked.isEmpty()) {
                    form.addSounds(picked);
                }
            }

            @Override
            public void preview(SoundEntry sound) {
                togglePreview(sound);
            }

            @Override
            public void translation(String key) {
                listener.onTranslationRequested(key);
            }
        });
        add(createToolbar(), BorderLayout.NORTH);

        list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        list.setCellRenderer(new EventRenderer());
        list.addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting() && !filling) {
                SoundEvent event = list.getSelectedValue();
                showDetail(event == null ? null : event.name());
            }
        });
        list.getInputMap().put(KeyStroke.getKeyStroke(KeyEvent.VK_DELETE, 0), "delete-event");
        list.getActionMap().put("delete-event", new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                if (selected != null && editable) {
                    listener.onEventDeleted(selected);
                }
            }
        });
        JScrollPane listScroll = new JScrollPane(list);
        listScroll.setBorder(BorderFactory.createEmptyBorder());
        listScroll.setMinimumSize(new Dimension(180, 0));

        detail.add(createFormCard(), FORM_CARD);
        detail.add(createEmptyCard(), EMPTY_CARD);
        detail.add(createNoneCard(), NONE_CARD);
        JSplitPane split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, listScroll, detail);
        split.setBorder(BorderFactory.createEmptyBorder());
        split.setContinuousLayout(true);
        split.setDividerLocation(320);
        split.setResizeWeight(0.25);
        add(split, BorderLayout.CENTER);
        detailCards.show(detail, EMPTY_CARD);
    }

    private JComponent createToolbar() {
        newEvent.setToolTipText("Build a new sound event: name, subtitle and sounds from the project and the game");
        newEvent.putClientProperty(FlatClientProperties.BUTTON_TYPE, FlatClientProperties.BUTTON_TYPE_BORDERLESS);
        newEvent.setFont(newEvent.getFont().deriveFont(Font.BOLD));
        newEvent.addActionListener(_ -> buildEvent());
        filter.putClientProperty(FlatClientProperties.PLACEHOLDER_TEXT, "Filter events and sounds");
        filter.putClientProperty(FlatClientProperties.TEXT_FIELD_SHOW_CLEAR_BUTTON, true);
        filter.getDocument().addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(DocumentEvent e) {
                refill();
            }

            @Override
            public void removeUpdate(DocumentEvent e) {
                refill();
            }

            @Override
            public void changedUpdate(DocumentEvent e) {
            }
        });
        summary.putClientProperty(FlatClientProperties.STYLE_CLASS, "small");
        summary.setForeground(UIManager.getColor("Label.disabledForeground"));
        notice.putClientProperty(FlatClientProperties.STYLE_CLASS, "small");
        notice.setForeground(UIManager.getColor("Actions.Yellow"));

        JPanel left = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        left.setOpaque(false);
        left.add(newEvent);
        left.add(filter);
        left.add(summary);
        JPanel bar = new JPanel(new BorderLayout(8, 0));
        bar.add(left, BorderLayout.WEST);
        bar.add(notice, BorderLayout.CENTER);
        bar.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, 1, 0, UIManager.getColor("Component.borderColor")),
                BorderFactory.createEmptyBorder(4, 4, 4, 8)));
        return bar;
    }

    private JComponent createFormCard() {
        detailTitle.putClientProperty(FlatClientProperties.STYLE_CLASS, "h3");
        deleteEvent.setToolTipText("Delete this event from the file (Delete in the list)");
        deleteEvent.addActionListener(_ -> {
            if (selected != null) {
                listener.onEventDeleted(selected);
            }
        });
        showRaw.setToolTipText("Switch to the raw JSON at this event");
        showRaw.addActionListener(_ -> {
            if (selected != null) {
                listener.onShowInRaw(selected);
            }
        });
        for (JButton button : List.of(deleteEvent, showRaw)) {
            button.setFocusable(false);
            button.putClientProperty(FlatClientProperties.BUTTON_TYPE, FlatClientProperties.BUTTON_TYPE_TOOLBAR_BUTTON);
        }
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 2, 0));
        buttons.setOpaque(false);
        buttons.add(showRaw);
        buttons.add(deleteEvent);
        JPanel header = new JPanel(new BorderLayout());
        header.setBorder(BorderFactory.createEmptyBorder(10, 14, 0, 14));
        header.add(detailTitle, BorderLayout.WEST);
        header.add(buttons, BorderLayout.EAST);
        JPanel card = new JPanel(new BorderLayout());
        card.add(header, BorderLayout.NORTH);
        card.add(form, BorderLayout.CENTER);
        return card;
    }

    /** No events at all: says what the file is for and offers the + button. */
    private JComponent createEmptyCard() {
        JLabel title = new JLabel("No sound events yet");
        title.putClientProperty(FlatClientProperties.STYLE_CLASS, "h2");
        JLabel text = new JLabel("A sound event names the sounds /playsound, jukebox songs and other packs play.");
        text.setForeground(UIManager.getColor("Label.disabledForeground"));
        JButton create = new JButton("New Sound Event", SoundIcons.add());
        create.putClientProperty(FlatClientProperties.BUTTON_TYPE, "default");
        create.addActionListener(_ -> buildEvent());
        JPanel box = new JPanel(new GridBagLayout());
        GridBagConstraints c = new GridBagConstraints();
        c.gridx = 0;
        c.insets = new Insets(4, 0, 4, 0);
        box.add(title, c);
        box.add(text, c);
        c.insets = new Insets(16, 0, 0, 0);
        box.add(create, c);
        return box;
    }

    private JComponent createNoneCard() {
        JLabel hint = new JLabel("Select a sound event, or create one with New Sound Event", JLabel.CENTER);
        hint.setForeground(UIManager.getColor("Label.disabledForeground"));
        JPanel card = new JPanel(new BorderLayout());
        card.add(hint, BorderLayout.CENTER);
        return card;
    }

    private void createModeSwitch() {
        modeSwitch.setOpaque(false);
        ButtonGroup group = new ButtonGroup();
        addModeButton(group, Mode.RAW, EditorModeIcons.text(), "Raw", "The file's JSON");
        addModeButton(group, Mode.STRUCTURED, EditorModeIcons.structured(), "Structured",
                "Sound events as a list and forms");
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

    /** The Raw / Structured switch, for the window to place in the editor tab's header. */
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
        modeButtons.get(Mode.STRUCTURED).setToolTipText(description == null ? "Sound events as a list and forms"
                : description);
    }

    @Override
    public void showMode(Mode mode) {
        modeButtons.get(mode).setSelected(true);
        layoutHandler.accept(mode);
    }

    @Override
    public void showEvents(List<SoundEvent> newEvents, boolean canEdit) {
        events = List.copyOf(newEvents);
        editable = canEdit;
        newEvent.setEnabled(canEdit);
        deleteEvent.setEnabled(canEdit);
        form.setEditable(canEdit);
        int sounds = events.stream().mapToInt(event -> event.sounds().size()).sum();
        summary.setText(events.size() + (events.size() == 1 ? " event · " : " events · ") + sounds
                + (sounds == 1 ? " sound" : " sounds"));
        refill();
    }

    @Override
    public void select(String name) {
        if (!filter.getText().isBlank() && events.stream().noneMatch(event -> event.name().equals(name)
                && matches(event, filterWords()))) {
            filter.setText("");
        }
        showDetail(name);
        selectInList(name);
    }

    @Override
    public void setNotice(String text) {
        notice.setText(text == null ? "" : text);
        notice.setToolTipText(text);
    }

    @Override
    public void setSuggestions(Suggestions newSuggestions) {
        suggestions = newSuggestions;
        form.setSuggestions(newSuggestions, null);
    }

    @Override
    public void setSoundChoices(List<SoundChoice> newChoices, String status) {
        choices = List.copyOf(newChoices);
        choicesStatus = status;
        if (picker != null) {
            picker.setChoices(choices, status);
        }
    }

    @Override
    public void showPreviewing(SoundEntry sound) {
        previewing = sound;
        form.setPreviewing(sound);
        if (building != null) {
            building.setPreviewing(sound);
        }
        if (picker != null) {
            picker.setPreviewing(sound);
        }
    }

    @Override
    public boolean confirm(String title, String message, String confirmLabel) {
        Object[] options = {confirmLabel, "Cancel"};
        return JOptionPane.showOptionDialog(SwingUtilities.getWindowAncestor(this), message, title,
                JOptionPane.YES_NO_OPTION, JOptionPane.QUESTION_MESSAGE, null, options, options[0]) == 0;
    }

    @Override
    public void applyTheme(Theme theme) {
        notice.setForeground(UIManager.getColor("Actions.Yellow"));
        summary.setForeground(UIManager.getColor("Label.disabledForeground"));
        SwingUtilities.updateComponentTreeUI(this);
    }

    @Override
    public boolean requestFocusInWindow() {
        return list.requestFocusInWindow();
    }

    private void togglePreview(SoundEntry sound) {
        if (previewing != null && previewing.equals(sound)) {
            listener.onStopPreview();
        } else {
            listener.onPreview(sound);
        }
    }

    /** Opens the picker over the window and waits; the sounds picked. */
    private List<SoundEntry> pickSounds() {
        Window owner = building != null ? SwingUtilities.getWindowAncestor(building)
                : SwingUtilities.getWindowAncestor(this);
        picker = new SoundPickerDialog(owner, listener::onPreview, listener::onStopPreview);
        try {
            picker.setChoices(choices, choicesStatus);
            picker.setPreviewing(previewing);
            return picker.pick().stream().map(SoundChoice::entry).toList();
        } finally {
            picker = null;
        }
    }

    // ---- The + dialog ----

    /** Builds a new event in a dialog: name, subtitle, sounds, and the JSON it becomes, then reports it. */
    private void buildEvent() {
        if (!editable) {
            return;
        }
        Window owner = SwingUtilities.getWindowAncestor(this);
        JDialog dialog = new JDialog(owner, "New Sound Event", Dialog.ModalityType.APPLICATION_MODAL);
        JTextArea json = new JTextArea(7, 40);
        json.setEditable(false);
        json.setFont(EditorTheme.editorFont());
        JButton create = new JButton("Create");
        SoundEvent[] result = new SoundEvent[1];
        SoundEventForm[] holder = new SoundEventForm[1];
        Runnable update = () -> {
            SoundEventForm built = holder[0];
            String problem = listener.nameProblem(built.nameText(), null);
            built.setNameProblem(built.nameText().isEmpty() ? null : problem);
            create.setEnabled(problem == null);
            SoundEvent event = built.event();
            json.setText(SoundsDocument.format(event.withName(suggestions.namespace() + ":" + event.name()), ""));
            json.setCaretPosition(0);
        };
        SoundEventForm built = new SoundEventForm(true, new SoundEventForm.Actions() {
            @Override
            public void changed() {
                update.run();
                holder[0].setSuggestions(suggestions, subtitleFor(holder[0].nameText()));
            }

            @Override
            public void addSounds() {
                List<SoundEntry> picked = pickSounds();
                if (!picked.isEmpty()) {
                    holder[0].addSounds(picked);
                }
            }

            @Override
            public void preview(SoundEntry sound) {
                togglePreview(sound);
            }

            @Override
            public void translation(String key) {
            }
        });
        holder[0] = built;
        building = built;
        built.setTranslationButtonAllowed(false);
        built.setSuggestions(suggestions, null);
        built.setEvent(new SoundEvent("", false, null, List.of()));
        built.setNameProblem(null);
        built.setPreferredSize(new Dimension(760, 400));

        JLabel jsonTitle = new JLabel("Written to sounds.json as (event shown with its namespace):");
        jsonTitle.putClientProperty(FlatClientProperties.STYLE_CLASS, "small");
        jsonTitle.setForeground(UIManager.getColor("Label.disabledForeground"));
        JScrollPane jsonScroll = new JScrollPane(json);
        JPanel preview = new JPanel(new BorderLayout(0, 4));
        preview.setBorder(BorderFactory.createEmptyBorder(0, 14, 0, 14));
        preview.add(jsonTitle, BorderLayout.NORTH);
        preview.add(jsonScroll, BorderLayout.CENTER);

        create.putClientProperty(FlatClientProperties.BUTTON_TYPE, "default");
        create.addActionListener(_ -> {
            result[0] = built.event();
            dialog.dispose();
        });
        JButton cancel = new JButton("Cancel");
        cancel.addActionListener(_ -> dialog.dispose());
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 8));
        buttons.add(create);
        buttons.add(cancel);
        JPanel south = new JPanel(new BorderLayout());
        south.add(preview, BorderLayout.CENTER);
        south.add(buttons, BorderLayout.SOUTH);

        JPanel content = new JPanel(new BorderLayout());
        content.add(built, BorderLayout.CENTER);
        content.add(south, BorderLayout.SOUTH);
        dialog.setContentPane(content);
        dialog.getRootPane().setDefaultButton(null);
        dialog.getRootPane().registerKeyboardAction(_ -> dialog.dispose(),
                KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), JComponent.WHEN_IN_FOCUSED_WINDOW);
        update.run();
        dialog.pack();
        dialog.setLocationRelativeTo(owner);
        SwingUtilities.invokeLater(built::focusName);
        try {
            dialog.setVisible(true);
        } finally {
            building = null;
            listener.onStopPreview();
        }
        if (result[0] != null) {
            listener.onEventCreated(result[0]);
        }
    }

    /** The subtitle key the game's convention gives an event: {@code subtitles.<namespace>.<name>}. */
    private String subtitleFor(String name) {
        return name.isEmpty() ? null : "subtitles." + suggestions.namespace() + "." + name.replace('/', '.');
    }

    // ---- The list ----

    private String[] filterWords() {
        return filter.getText().strip().toLowerCase(Locale.ROOT).split("\\s+");
    }

    private static boolean matches(SoundEvent event, String[] words) {
        StringBuilder haystack = new StringBuilder(event.name()).append(' ');
        if (event.subtitle() != null) {
            haystack.append(event.subtitle()).append(' ');
        }
        event.sounds().forEach(sound -> haystack.append(sound.name()).append(' '));
        String text = haystack.toString().toLowerCase(Locale.ROOT);
        for (String word : words) {
            if (!word.isEmpty() && !text.contains(word)) {
                return false;
            }
        }
        return true;
    }

    /** Fills the list with the events the filter lets through, keeping the selection. */
    private void refill() {
        String[] words = filterWords();
        List<SoundEvent> matching = new ArrayList<>();
        for (SoundEvent event : events) {
            if (matches(event, words)) {
                matching.add(event);
            }
        }
        filling = true;
        try {
            shown.clear();
            shown.addAll(matching);
        } finally {
            filling = false;
        }
        if (selected != null && events.stream().noneMatch(event -> event.name().equals(selected))) {
            selected = null;
        }
        if (selected == null && !matching.isEmpty() && filter.getText().isBlank()) {
            selected = matching.getFirst().name();
        }
        showDetail(selected);
        selectInList(selected);
    }

    private void selectInList(String name) {
        filling = true;
        try {
            list.clearSelection();
            for (int i = 0; i < shown.size(); i++) {
                if (shown.get(i).name().equals(name)) {
                    list.setSelectedIndex(i);
                    list.ensureIndexIsVisible(i);
                    break;
                }
            }
        } finally {
            filling = false;
        }
    }

    private void showDetail(String name) {
        SoundEvent event = name == null ? null
                : events.stream().filter(candidate -> candidate.name().equals(name)).findFirst().orElse(null);
        selected = event == null ? null : event.name();
        if (event == null) {
            detailCards.show(detail, events.isEmpty() ? EMPTY_CARD : NONE_CARD);
            return;
        }
        detailTitle.setText(suggestions.namespace().isEmpty() ? event.name()
                : suggestions.namespace() + ":" + event.name());
        form.setNameProblem(null);
        form.setEvent(event);
        detailCards.show(detail, FORM_CARD);
    }

    /** Name in the editor font, then how many sounds and the subtitle, greyed. */
    private static final class EventRenderer implements ListCellRenderer<SoundEvent> {
        private final JLabel name = new JLabel();
        private final JLabel info = new JLabel();
        private final JPanel row = new JPanel();

        EventRenderer() {
            row.setLayout(new BoxLayout(row, BoxLayout.Y_AXIS));
            row.setBorder(BorderFactory.createEmptyBorder(4, 8, 4, 8));
            row.add(name);
            row.add(info);
            info.putClientProperty(FlatClientProperties.STYLE_CLASS, "small");
        }

        @Override
        public java.awt.Component getListCellRendererComponent(JList<? extends SoundEvent> source, SoundEvent event,
                                                               int index, boolean isSelected, boolean cellHasFocus) {
            name.setText(event.name());
            name.setFont(EditorTheme.editorFont());
            int count = event.sounds().size();
            String text = count + (count == 1 ? " sound" : " sounds");
            if (event.replace()) {
                text += " · replaces";
            }
            if (event.subtitle() != null) {
                text += " · " + event.subtitle();
            }
            info.setText(text);
            row.setBackground(isSelected ? source.getSelectionBackground() : source.getBackground());
            name.setForeground(isSelected ? source.getSelectionForeground() : source.getForeground());
            info.setForeground(isSelected ? source.getSelectionForeground()
                    : UIManager.getColor("Label.disabledForeground"));
            row.setToolTipText(event.name());
            return row;
        }
    }
}
