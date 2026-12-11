package com.asdrucorp.intellip.ui.editor;

import com.asdrucorp.intellip.settings.KeyAction;
import com.asdrucorp.intellip.ui.KeyBindings;
import com.formdev.flatlaf.FlatClientProperties;
import org.fife.ui.rsyntaxtextarea.RSyntaxTextArea;
import org.fife.ui.rtextarea.SearchContext;
import org.fife.ui.rtextarea.SearchEngine;
import org.fife.ui.rtextarea.SearchResult;

import javax.swing.AbstractAction;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTextField;
import javax.swing.JToggleButton;
import javax.swing.KeyStroke;
import javax.swing.UIManager;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.awt.event.ActionEvent;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.util.function.Supplier;
import java.util.regex.PatternSyntaxException;

/**
 * The find and replace bar above an editor ({@code Ctrl+F}, {@code Ctrl+R} with the replace row). Everything it does is
 * about the text area it sits on, so it needs no presenter: it searches with RSyntaxTextArea's own search engine, marks
 * every match, and steps with Enter / Shift+Enter (or F3 / Shift+F3 from the editor).
 */
final class FindBar extends JPanel {

    private final RSyntaxTextArea area;
    private final SearchContext context = new SearchContext();
    private final JTextField find = new JTextField(24);
    private final JTextField replace = new JTextField(24);
    private final JToggleButton matchCase = toggle("Cc", "Match case");
    private final JToggleButton wholeWord = toggle("W", "Words");
    private final JToggleButton regex = toggle(".*", "Regex");
    private final JToggleButton expand = toggle("›", "Toggle Replace");
    private final JLabel status = new JLabel(" ");
    private final JPanel replaceRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));

    FindBar(RSyntaxTextArea area) {
        super(new BorderLayout());
        this.area = area;
        setVisible(false);
        setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, 1, 0, UIManager.getColor("Component.borderColor")),
                BorderFactory.createEmptyBorder(4, 6, 4, 6)));
        context.setSearchWrap(true);
        context.setMarkAll(true);

        find.putClientProperty(FlatClientProperties.PLACEHOLDER_TEXT, "Find");
        replace.putClientProperty(FlatClientProperties.PLACEHOLDER_TEXT, "Replace");

        JButton previous = button("↑", "Previous match (Shift+Enter)");
        previous.addActionListener(_ -> step(false));
        JButton next = button("↓", "Next match (Enter)");
        next.addActionListener(_ -> step(true));
        JButton close = button("×", "Close (Esc)");
        close.addActionListener(_ -> close());
        JButton replaceOne = new JButton("Replace");
        replaceOne.addActionListener(_ -> replaceCurrent());
        JButton replaceAll = new JButton("Replace All");
        replaceAll.addActionListener(_ -> replaceEverything());

        expand.setToolTipText("Toggle Replace");
        expand.setFocusable(false);
        expand.putClientProperty(FlatClientProperties.BUTTON_TYPE, FlatClientProperties.BUTTON_TYPE_TOOLBAR_BUTTON);
        expand.addActionListener(_ -> showReplace(expand.isSelected()));

        JPanel findRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        findRow.add(expand);
        findRow.add(find);
        findRow.add(previous);
        findRow.add(next);
        findRow.add(matchCase);
        findRow.add(wholeWord);
        findRow.add(regex);
        findRow.add(status);
        replaceRow.add(Box.createHorizontalStrut(expand.getPreferredSize().width));
        replaceRow.add(replace);
        replaceRow.add(replaceOne);
        replaceRow.add(replaceAll);
        replaceRow.setVisible(false);

        JPanel rows = new JPanel();
        rows.setLayout(new BoxLayout(rows, BoxLayout.Y_AXIS));
        rows.add(findRow);
        rows.add(Box.createVerticalStrut(4));
        rows.add(replaceRow);
        add(rows, BorderLayout.CENTER);
        JPanel east = new JPanel(new BorderLayout());
        east.add(close, BorderLayout.NORTH);
        add(east, BorderLayout.EAST);

        find.getDocument().addDocumentListener((SimpleDocumentListener) this::queryChanged);
        for (JToggleButton option : new JToggleButton[]{matchCase, wholeWord, regex}) {
            option.addActionListener(_ -> queryChanged());
        }
        bind(find, KeyEvent.VK_ENTER, 0, () -> step(true));
        bind(find, KeyEvent.VK_ENTER, InputEvent.SHIFT_DOWN_MASK, () -> step(false));
        bind(replace, KeyEvent.VK_ENTER, 0, this::replaceCurrent);
        for (JComponent field : new JComponent[]{find, replace}) {
            bind(field, KeyEvent.VK_ESCAPE, 0, this::close);
            KeyBindings.bind(field, JComponent.WHEN_FOCUSED, KeyAction.FIND_NEXT, () -> step(true));
            KeyBindings.bind(field, JComponent.WHEN_FOCUSED, KeyAction.FIND_PREVIOUS, () -> step(false));
        }
    }

    /** Shows the bar; the selected text (a single line) becomes the search text. */
    void open(boolean withReplace) {
        String selected = area.getSelectedText();
        if (selected != null && !selected.isEmpty() && selected.indexOf('\n') < 0) {
            find.setText(selected);
        }
        showReplace(withReplace || replaceRow.isVisible());
        setVisible(true);
        revalidate();
        find.requestFocusInWindow();
        find.selectAll();
        queryChanged();
    }

    private void showReplace(boolean shown) {
        replaceRow.setVisible(shown);
        expand.setSelected(shown);
        expand.setText(shown ? "⌄" : "›");
        revalidate();
    }

    /** F3 / Shift+F3 from the editor: the next or previous match; opens the bar when nothing was searched yet. */
    void step(boolean forward) {
        if (find.getText().isEmpty()) {
            open(replaceRow.isVisible());
            return;
        }
        context.setSearchForward(forward);
        update(() -> SearchEngine.find(area, context), false);
    }

    void close() {
        if (!isVisible()) {
            return;
        }
        setVisible(false);
        context.setSearchFor("");
        SearchEngine.markAll(area, context);
        area.requestFocusInWindow();
    }

    private void queryChanged() {
        context.setSearchFor(find.getText());
        context.setMatchCase(matchCase.isSelected());
        context.setWholeWord(wholeWord.isSelected());
        context.setRegularExpression(regex.isSelected());
        if (find.getText().isEmpty()) {
            SearchEngine.markAll(area, context);
            status.setText(" ");
            invalid(false);
            return;
        }
        // Search from the start of the current match, so typing more of a word keeps the match it is on.
        area.setCaretPosition(Math.min(area.getSelectionStart(), area.getSelectionEnd()));
        context.setSearchForward(true);
        update(() -> SearchEngine.find(area, context), true);
    }

    private void replaceCurrent() {
        context.setReplaceWith(replace.getText());
        context.setSearchForward(true);
        update(() -> SearchEngine.replace(area, context), false);
    }

    private void replaceEverything() {
        context.setReplaceWith(replace.getText());
        try {
            SearchResult result = SearchEngine.replaceAll(area, context);
            status.setText(result.getCount() == 0 ? "No matches" : result.getCount() + " replaced");
            SearchEngine.markAll(area, context);
        } catch (PatternSyntaxException e) {
            invalid(true);
        }
    }

    private void update(Supplier<SearchResult> search, boolean typing) {
        try {
            SearchResult result = search.get();
            int marked = SearchEngine.markAll(area, context).getMarkedCount();
            invalid(false);
            status.setText(result.wasFound() ? marked + (marked == 1 ? " match" : " matches")
                    : typing ? "No matches" : "No more matches");
            find.putClientProperty(FlatClientProperties.OUTLINE, result.wasFound() || find.getText().isEmpty() ? null : "warning");
        } catch (PatternSyntaxException e) {
            invalid(true);
        }
    }

    private void invalid(boolean invalid) {
        if (invalid) {
            status.setText("Invalid regex");
            find.putClientProperty(FlatClientProperties.OUTLINE, "error");
        } else if (find.getText().isEmpty()) {
            find.putClientProperty(FlatClientProperties.OUTLINE, null);
        }
    }

    private static void bind(JComponent component, int key, int modifiers, Runnable action) {
        String name = "find-" + key + "-" + modifiers;
        component.getInputMap(JComponent.WHEN_FOCUSED).put(KeyStroke.getKeyStroke(key, modifiers), name);
        component.getActionMap().put(name, new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                action.run();
            }
        });
    }

    private static JToggleButton toggle(String text, String tooltip) {
        JToggleButton button = new JToggleButton(text);
        button.setToolTipText(tooltip);
        button.setFocusable(false);
        button.putClientProperty(FlatClientProperties.BUTTON_TYPE, FlatClientProperties.BUTTON_TYPE_TOOLBAR_BUTTON);
        return button;
    }

    private static JButton button(String text, String tooltip) {
        JButton button = new JButton(text);
        button.setToolTipText(tooltip);
        button.setFocusable(false);
        button.putClientProperty(FlatClientProperties.BUTTON_TYPE, FlatClientProperties.BUTTON_TYPE_TOOLBAR_BUTTON);
        return button;
    }

    /** A document listener that reacts the same way to every kind of change. */
    @FunctionalInterface
    private interface SimpleDocumentListener extends DocumentListener {
        void changed();

        @Override
        default void insertUpdate(DocumentEvent e) {
            changed();
        }

        @Override
        default void removeUpdate(DocumentEvent e) {
            changed();
        }

        @Override
        default void changedUpdate(DocumentEvent e) {
            changed();
        }
    }
}
