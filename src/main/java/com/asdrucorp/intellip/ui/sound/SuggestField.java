package com.asdrucorp.intellip.ui.sound;

import com.asdrucorp.intellip.ui.editor.EditorTheme;

import javax.swing.AbstractAction;
import javax.swing.BorderFactory;
import javax.swing.DefaultListModel;
import javax.swing.JComponent;
import javax.swing.JList;
import javax.swing.JPopupMenu;
import javax.swing.JScrollPane;
import javax.swing.JTextField;
import javax.swing.KeyStroke;
import javax.swing.ListSelectionModel;
import javax.swing.SwingUtilities;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import java.awt.Dimension;
import java.awt.event.ActionEvent;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * A text field that offers matching words from a list below it while typing (words starting with the text first, then
 * words containing it). Up/Down pick, Enter or a click takes one, Escape closes; Ctrl+Space shows them all.
 */
public final class SuggestField extends JTextField {

    private static final int MAX_SHOWN = 200;

    private final DefaultListModel<String> shown = new DefaultListModel<>();
    private final JList<String> list = new JList<>(shown);
    private final JPopupMenu popup = new JPopupMenu();
    private List<String> words = List.of();
    private boolean setting;
    private Runnable onAccept = () -> { };

    public SuggestField(int columns) {
        super(columns);
        setFont(EditorTheme.editorFont());
        list.setFont(EditorTheme.editorFont());
        list.setFocusable(false);
        list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        JScrollPane scroll = new JScrollPane(list);
        scroll.setBorder(BorderFactory.createEmptyBorder());
        popup.setFocusable(false);
        popup.add(scroll);
        list.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                int index = list.locationToIndex(e.getPoint());
                if (index >= 0) {
                    take(shown.get(index));
                }
            }
        });
        getDocument().addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(DocumentEvent e) {
                changed();
            }

            @Override
            public void removeUpdate(DocumentEvent e) {
                changed();
            }

            @Override
            public void changedUpdate(DocumentEvent e) {
            }
        });
        addFocusListener(new FocusAdapter() {
            @Override
            public void focusLost(FocusEvent e) {
                popup.setVisible(false);
            }
        });
        bind(KeyEvent.VK_DOWN, 0, "suggest-down", () -> move(1));
        bind(KeyEvent.VK_UP, 0, "suggest-up", () -> move(-1));
        bind(KeyEvent.VK_ESCAPE, 0, "suggest-close", () -> popup.setVisible(false));
        bind(KeyEvent.VK_SPACE, KeyEvent.CTRL_DOWN_MASK, "suggest-all", () -> showMatches(""));
        addActionListener(_ -> {
            if (popup.isVisible() && list.getSelectedValue() != null) {
                take(list.getSelectedValue());
            } else {
                popup.setVisible(false);
                onAccept.run();
            }
        });
    }

    /** The words to offer. */
    public void setWords(List<String> words) {
        this.words = List.copyOf(words);
    }

    /** Called when the user presses Enter on the text or takes a suggestion. */
    public void setOnAccept(Runnable onAccept) {
        this.onAccept = onAccept;
    }

    /** Sets the text without offering suggestions. */
    public void setTextQuietly(String text) {
        setting = true;
        try {
            setText(text);
        } finally {
            setting = false;
        }
    }

    private void bind(int key, int modifiers, String name, Runnable action) {
        getInputMap(JComponent.WHEN_FOCUSED).put(KeyStroke.getKeyStroke(key, modifiers), name);
        getActionMap().put(name, new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                action.run();
            }
        });
    }

    private void changed() {
        if (!setting && isFocusOwner()) {
            SwingUtilities.invokeLater(() -> showMatches(getText()));
        }
    }

    private void showMatches(String text) {
        String query = text.strip().toLowerCase(Locale.ROOT);
        List<String> starts = new ArrayList<>();
        List<String> contains = new ArrayList<>();
        for (String word : words) {
            String lower = word.toLowerCase(Locale.ROOT);
            if (lower.startsWith(query)) {
                starts.add(word);
            } else if (lower.contains(query)) {
                contains.add(word);
            }
            if (starts.size() >= MAX_SHOWN) {
                break;
            }
        }
        starts.addAll(contains);
        List<String> matches = starts.subList(0, Math.min(MAX_SHOWN, starts.size()));
        if (matches.isEmpty() || matches.size() == 1 && matches.getFirst().equals(getText()) || !isShowing()) {
            popup.setVisible(false);
            return;
        }
        shown.clear();
        matches.forEach(shown::addElement);
        list.setVisibleRowCount(Math.min(10, matches.size()));
        list.clearSelection();
        popup.setPopupSize(new Dimension(Math.max(getWidth(), 240),
                list.getPreferredScrollableViewportSize().height + 6));
        if (!popup.isVisible()) {
            popup.show(this, 0, getHeight());
        }
        popup.revalidate();
        popup.repaint();
    }

    private void move(int step) {
        if (!popup.isVisible()) {
            showMatches(getText());
            return;
        }
        int size = shown.size();
        int next = list.getSelectedIndex() < 0 ? (step > 0 ? 0 : size - 1)
                : Math.floorMod(list.getSelectedIndex() + step, size);
        list.setSelectedIndex(next);
        list.ensureIndexIsVisible(next);
    }

    private void take(String word) {
        popup.setVisible(false);
        setTextQuietly(word);
        onAccept.run();
    }
}
