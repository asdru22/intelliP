package com.asdrucorp.intellip.ui;

import com.asdrucorp.intellip.presenter.NewItemView;
import com.asdrucorp.intellip.ui.editor.EditorTheme;
import com.asdrucorp.intellip.ui.sound.SuggestField;
import com.formdev.flatlaf.FlatClientProperties;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JMenuItem;
import javax.swing.JPopupMenu;
import javax.swing.JScrollPane;
import javax.swing.JPanel;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.KeyStroke;
import javax.swing.UIManager;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.text.JTextComponent;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.FlowLayout;
import java.awt.Frame;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.event.KeyEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.util.List;

/**
 * The New Item dialog (Tools → New Item…). Passive: it reports every edit as a complete {@link NewItemView.Form} and
 * shows whatever the presenter pushes.
 */
public final class NewItemDialog extends JDialog implements NewItemView {

    private final JTextField id = new JTextField(32);
    private final SuggestField baseItem = new SuggestField(32);
    private final JTextField translation = new JTextField(32);
    private final JTextArea modifiers = new JTextArea(6, 48);
    private final JButton addModifier = new JButton("Add Item Modifier");
    private List<String> knownModifiers = List.of();
    private final JTextArea files = new JTextArea(6, 48);
    private final JLabel validation = new JLabel(" ");
    private final JButton create = new JButton("Create");
    private final JButton cancel = new JButton("Cancel");

    private Listener listener;
    private boolean adjusting;

    public NewItemDialog(Frame owner) {
        super(owner, "New Item", true);
        setDefaultCloseOperation(DO_NOTHING_ON_CLOSE);
        addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent e) {
                listener.onCancelRequested();
            }
        });
        getRootPane().registerKeyboardAction(_ -> listener.onCancelRequested(),
                KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), JComponent.WHEN_IN_FOCUSED_WINDOW);
        getRootPane().setDefaultButton(create);

        id.setFont(EditorTheme.editorFont());
        id.putClientProperty(FlatClientProperties.PLACEHOLDER_TEXT, "e.g. my_pack:ruby_sword");
        baseItem.putClientProperty(FlatClientProperties.PLACEHOLDER_TEXT, "Ctrl+Space lists the game's items");
        translation.putClientProperty(FlatClientProperties.PLACEHOLDER_TEXT, "en_us name, e.g. Ruby Sword");
        modifiers.setFont(EditorTheme.editorFont());
        modifiers.setTabSize(2);
        modifiers.putClientProperty(FlatClientProperties.PLACEHOLDER_TEXT,
                "none; e.g. \"my_pack:item/add_lore\" or {\"function\": \"minecraft:reference\", \"name\": …}");
        modifiers.setToolTipText("Loot functions the entry applies last, as JSON values separated by commas. "
                + "Remembered as the project's default.");
        addModifier.setToolTipText("Adds one of the project's item modifiers, written as this version reads it");
        addModifier.setEnabled(false);
        addModifier.addActionListener(_ -> showModifierMenu());
        files.setEditable(false);
        files.setFocusable(false);
        files.setFont(EditorTheme.editorFont());
        files.setOpaque(false);

        JPanel form = new JPanel(new GridBagLayout());
        form.setBorder(BorderFactory.createEmptyBorder(16, 20, 8, 20));
        row(form, 0, "Item id:", id);
        row(form, 1, "Base item:", baseItem);
        row(form, 2, "Name (en_us):", translation);
        JLabel modifiersLabel = new JLabel("Item modifiers:");
        modifiersLabel.setLabelFor(modifiers);
        GridBagConstraints labelAt = constraints(0, 3, 1, new Insets(8, 0, 4, 12));
        labelAt.anchor = GridBagConstraints.FIRST_LINE_START;
        form.add(modifiersLabel, labelAt);
        JPanel modifiersPanel = new JPanel(new BorderLayout(0, 4));
        modifiersPanel.setOpaque(false);
        modifiersPanel.add(new JScrollPane(modifiers), BorderLayout.CENTER);
        JPanel addRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        addRow.setOpaque(false);
        addRow.add(addModifier);
        modifiersPanel.add(addRow, BorderLayout.SOUTH);
        GridBagConstraints fieldAt = constraints(1, 3, 1, new Insets(4, 0, 4, 0));
        fieldAt.weightx = 1;
        fieldAt.fill = GridBagConstraints.HORIZONTAL;
        form.add(modifiersPanel, fieldAt);
        JLabel filesLabel = new JLabel("Creates:");
        filesLabel.setForeground(UIManager.getColor("Label.disabledForeground"));
        GridBagConstraints c = constraints(0, 4, 2, new Insets(14, 0, 4, 0));
        form.add(filesLabel, c);
        c = constraints(0, 5, 2, new Insets(0, 0, 4, 0));
        c.weighty = 1;
        c.fill = GridBagConstraints.BOTH;
        form.add(files, c);

        JPanel footer = new JPanel(new BorderLayout(12, 0));
        footer.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(1, 0, 0, 0, UIManager.getColor("Component.borderColor")),
                BorderFactory.createEmptyBorder(10, 20, 10, 20)));
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        buttons.setOpaque(false);
        buttons.add(cancel);
        buttons.add(create);
        footer.add(validation, BorderLayout.CENTER);
        footer.add(buttons, BorderLayout.EAST);

        JPanel content = new JPanel(new BorderLayout());
        content.add(form, BorderLayout.CENTER);
        content.add(footer, BorderLayout.SOUTH);
        setContentPane(content);

        for (JTextComponent field : List.of(id, baseItem, translation, modifiers)) {
            field.getDocument().addDocumentListener(new DocumentListener() {
                @Override
                public void insertUpdate(DocumentEvent e) {
                    fireChanged();
                }

                @Override
                public void removeUpdate(DocumentEvent e) {
                    fireChanged();
                }

                @Override
                public void changedUpdate(DocumentEvent e) {
                }
            });
        }
        create.addActionListener(_ -> listener.onCreateRequested());
        cancel.addActionListener(_ -> listener.onCancelRequested());
    }

    private static void row(JPanel panel, int y, String label, JComponent field) {
        JLabel text = new JLabel(label);
        text.setLabelFor(field);
        panel.add(text, constraints(0, y, 1, new Insets(4, 0, 4, 12)));
        GridBagConstraints c = constraints(1, y, 1, new Insets(4, 0, 4, 0));
        c.weightx = 1;
        c.fill = GridBagConstraints.HORIZONTAL;
        panel.add(field, c);
    }

    private static GridBagConstraints constraints(int x, int y, int width, Insets insets) {
        GridBagConstraints c = new GridBagConstraints();
        c.gridx = x;
        c.gridy = y;
        c.gridwidth = width;
        c.anchor = GridBagConstraints.LINE_START;
        c.fill = width > 1 ? GridBagConstraints.HORIZONTAL : GridBagConstraints.NONE;
        c.insets = insets;
        return c;
    }

    private void fireChanged() {
        if (!adjusting && listener != null) {
            listener.onFormChanged(new Form(id.getText(), baseItem.getText(), translation.getText(), modifiers.getText()));
        }
    }

    @Override
    public void setListener(Listener listener) {
        this.listener = listener;
    }

    @Override
    public void setForm(Form form) {
        adjusting = true;
        try {
            setIfChanged(id, form.id());
            if (!baseItem.getText().equals(form.baseItem())) {
                baseItem.setTextQuietly(form.baseItem());
            }
            setIfChanged(translation, form.translation());
            if (!modifiers.getText().equals(form.modifiers())) {
                modifiers.setText(form.modifiers());
            }
        } finally {
            adjusting = false;
        }
    }

    private static void setIfChanged(JTextField field, String text) {
        if (!field.getText().equals(text)) {
            field.setText(text);
        }
    }

    @Override
    public void setBaseItems(List<String> items) {
        baseItem.setWords(items);
    }

    @Override
    public void setModifiers(List<String> ids) {
        knownModifiers = List.copyOf(ids);
        addModifier.setEnabled(!ids.isEmpty());
    }

    private void showModifierMenu() {
        JPopupMenu menu = new JPopupMenu();
        for (String modifier : knownModifiers) {
            JMenuItem item = new JMenuItem(modifier);
            item.addActionListener(_ -> listener.onModifierChosen(modifier));
            menu.add(item);
        }
        menu.show(addModifier, 0, addModifier.getHeight());
    }

    @Override
    public void setFiles(List<String> lines) {
        files.setText(String.join("\n", lines));
    }

    @Override
    public void setValidationMessage(String message) {
        validation.setText(message == null ? " " : message);
        Color red = UIManager.getColor("Actions.Red");
        validation.setForeground(red == null ? Color.RED : red);
    }

    @Override
    public void setCreateEnabled(boolean enabled) {
        create.setEnabled(enabled);
    }

    @Override
    public void open() {
        pack();
        setLocationRelativeTo(getOwner());
        id.requestFocusInWindow();
        id.setCaretPosition(id.getText().length());
        setVisible(true);
    }

    @Override
    public void close() {
        dispose();
    }
}
