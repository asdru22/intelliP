package com.asdrucorp.intellip.ui.search;

import com.asdrucorp.intellip.presenter.SearchView;
import com.asdrucorp.intellip.presenter.Theme;
import com.asdrucorp.intellip.project.ProjectSearch;
import com.formdev.flatlaf.FlatClientProperties;

import javax.swing.AbstractAction;
import javax.swing.AbstractListModel;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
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
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Frame;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.event.ActionEvent;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.List;

/**
 * The search window, laid out like JetBrains' Find in Files: a query with option toggles, a replace row, and the results
 * below it. Passive: it reports the query on every change and the result the user opens; the presenter fills the list.
 * Not modal, so a result can be opened while the window stays up for the next one.
 */
public final class SearchDialog extends JDialog implements SearchView {

    private final JToggleButton textMode = new JToggleButton("In Files");
    private final JToggleButton filesMode = new JToggleButton("File Names");
    private final JTextField query = new JTextField(32);
    private final JToggleButton matchCase = toggle("Cc", "Match case");
    private final JToggleButton wholeWord = toggle("W", "Words");
    private final JToggleButton regex = toggle(".*", "Regex");
    private final JTextField replacement = new JTextField(32);
    private final JPanel replaceRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
    private final JPanel queryRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
    private final ResultModel model = new ResultModel();
    private final JList<Result> results = new JList<>(model);
    private final JLabel summary = new JLabel(" ");

    private Listener listener;
    private Mode mode = Mode.TEXT;

    public SearchDialog(Frame owner) {
        super(owner, "Search", false);
        setDefaultCloseOperation(HIDE_ON_CLOSE);

        query.putClientProperty(FlatClientProperties.PLACEHOLDER_TEXT, "Search");
        replacement.putClientProperty(FlatClientProperties.PLACEHOLDER_TEXT, "Replace with");
        textMode.setFocusable(false);
        filesMode.setFocusable(false);
        textMode.addActionListener(_ -> switchTo(Mode.TEXT));
        filesMode.addActionListener(_ -> switchTo(Mode.FILES));

        JPanel modes = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        modes.add(textMode);
        modes.add(filesMode);
        queryRow.add(query);
        queryRow.add(matchCase);
        queryRow.add(wholeWord);
        queryRow.add(regex);
        replaceRow.add(replacement);
        JButton replaceAll = new JButton("Replace All");
        replaceRow.add(replaceAll);
        JPanel top = new JPanel();
        top.setLayout(new BoxLayout(top, BoxLayout.Y_AXIS));
        for (JPanel row : new JPanel[]{modes, queryRow, replaceRow}) {
            row.setAlignmentX(Component.LEFT_ALIGNMENT);
            top.add(row);
            top.add(Box.createVerticalStrut(6));
        }
        top.setBorder(BorderFactory.createEmptyBorder(8, 8, 2, 8));

        results.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        results.setCellRenderer(new ResultRenderer());
        results.setFixedCellHeight(results.getFontMetrics(results.getFont()).getHeight() + 4);
        results.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() == 2) {
                    activate();
                }
            }
        });
        bind(results, KeyEvent.VK_ENTER, 0, this::activate);

        summary.setBorder(BorderFactory.createEmptyBorder(4, 10, 6, 10));
        add(top, BorderLayout.NORTH);
        JScrollPane scroll = new JScrollPane(results);
        scroll.setBorder(BorderFactory.createMatteBorder(1, 0, 1, 0, UIManager.getColor("Component.borderColor")));
        add(scroll, BorderLayout.CENTER);
        add(summary, BorderLayout.SOUTH);
        setMinimumSize(new Dimension(520, 320));
        setSize(780, 520);

        DocumentListener changed = new DocumentListener() {
            @Override
            public void insertUpdate(DocumentEvent e) {
                fire();
            }

            @Override
            public void removeUpdate(DocumentEvent e) {
                fire();
            }

            @Override
            public void changedUpdate(DocumentEvent e) {
            }
        };
        query.getDocument().addDocumentListener(changed);
        for (JToggleButton option : new JToggleButton[]{matchCase, wholeWord, regex}) {
            option.addActionListener(_ -> fire());
        }
        replaceAll.addActionListener(_ -> listener.onReplaceRequested(currentQuery(), replacement.getText()));
        bind(query, KeyEvent.VK_ENTER, 0, this::activate);
        bind(query, KeyEvent.VK_DOWN, 0, () -> moveSelection(1));
        bind(query, KeyEvent.VK_UP, 0, () -> moveSelection(-1));
        getRootPane().registerKeyboardAction(_ -> setVisible(false), KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0),
                JComponent.WHEN_IN_FOCUSED_WINDOW);
        // Ctrl+Shift+F and Ctrl+Shift+N switch the window's mode while it is up.
        getRootPane().registerKeyboardAction(_ -> switchTo(Mode.TEXT),
                KeyStroke.getKeyStroke(KeyEvent.VK_F, InputEvent.CTRL_DOWN_MASK | InputEvent.SHIFT_DOWN_MASK),
                JComponent.WHEN_IN_FOCUSED_WINDOW);
        getRootPane().registerKeyboardAction(_ -> switchTo(Mode.FILES),
                KeyStroke.getKeyStroke(KeyEvent.VK_N, InputEvent.CTRL_DOWN_MASK | InputEvent.SHIFT_DOWN_MASK),
                JComponent.WHEN_IN_FOCUSED_WINDOW);
        showMode(Mode.TEXT);
    }

    @Override
    public void setListener(Listener listener) {
        this.listener = listener;
    }

    @Override
    public void show(Mode requested) {
        if (!isVisible()) {
            setLocationRelativeTo(getOwner());
        }
        showMode(requested);
        setVisible(true);
        toFront();
        query.requestFocusInWindow();
        query.selectAll();
        fire();
    }

    @Override
    public void showUsages(String title, List<Result> rows, String message) {
        if (!isVisible()) {
            setLocationRelativeTo(getOwner());
        }
        showMode(Mode.USAGES);
        setTitle(title);
        showResults(rows, message);
        setVisible(true);
        toFront();
        results.requestFocusInWindow();
    }

    @Override
    public void close() {
        setVisible(false);
    }

    private void switchTo(Mode requested) {
        showMode(requested);
        query.requestFocusInWindow();
        fire();
    }

    private void showMode(Mode requested) {
        mode = requested;
        textMode.setSelected(requested == Mode.TEXT);
        filesMode.setSelected(requested == Mode.FILES);
        queryRow.setVisible(requested != Mode.USAGES);
        replaceRow.setVisible(requested == Mode.TEXT);
        matchCase.setVisible(requested == Mode.TEXT);
        wholeWord.setVisible(requested == Mode.TEXT);
        regex.setVisible(requested == Mode.TEXT);
        setTitle(requested == Mode.TEXT ? "Find in Files" : "Go to File");
        revalidate();
    }

    private ProjectSearch.Query currentQuery() {
        return new ProjectSearch.Query(query.getText(), matchCase.isSelected(), wholeWord.isSelected(), regex.isSelected());
    }

    private void fire() {
        if (listener != null) {
            listener.onQueryChanged(mode, currentQuery());
        }
    }

    private void activate() {
        Result selected = results.getSelectedValue();
        if (selected == null && model.getSize() > 0) {
            selected = model.getElementAt(0);
        }
        if (selected != null) {
            listener.onResultActivated(mode, selected);
        }
    }

    private void moveSelection(int step) {
        if (model.getSize() == 0) {
            return;
        }
        int next = Math.clamp(results.getSelectedIndex() + step, 0, model.getSize() - 1);
        results.setSelectedIndex(next);
        results.ensureIndexIsVisible(next);
    }

    @Override
    public void showResults(List<Result> rows, String message) {
        model.set(rows);
        if (model.getSize() > 0) {
            results.setSelectedIndex(0);
        }
        summary.setText(message.isEmpty() ? " " : message);
    }

    @Override
    public boolean confirm(String title, String message, String confirmLabel) {
        Object[] options = {confirmLabel, "Cancel"};
        return JOptionPane.showOptionDialog(this, message, title, JOptionPane.OK_CANCEL_OPTION,
                JOptionPane.QUESTION_MESSAGE, null, options, options[0]) == 0;
    }

    @Override
    public void applyTheme(Theme theme) {
        SwingUtilities.updateComponentTreeUI(this);
    }

    private static JToggleButton toggle(String text, String tooltip) {
        JToggleButton button = new JToggleButton(text);
        button.setToolTipText(tooltip);
        button.setFocusable(false);
        button.putClientProperty(FlatClientProperties.BUTTON_TYPE, FlatClientProperties.BUTTON_TYPE_TOOLBAR_BUTTON);
        return button;
    }

    private static void bind(JComponent component, int key, int modifiers, Runnable action) {
        String name = "search-" + key;
        component.getInputMap(JComponent.WHEN_FOCUSED).put(KeyStroke.getKeyStroke(key, modifiers), name);
        component.getActionMap().put(name, new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                action.run();
            }
        });
    }

    /** All rows at once: one change event instead of one per row. */
    private static final class ResultModel extends AbstractListModel<Result> {
        private List<Result> rows = List.of();

        void set(List<Result> next) {
            int old = rows.size();
            rows = next;
            if (old > 0) {
                fireIntervalRemoved(this, 0, old - 1);
            }
            if (!next.isEmpty()) {
                fireIntervalAdded(this, 0, next.size() - 1);
            }
        }

        @Override
        public int getSize() {
            return rows.size();
        }

        @Override
        public Result getElementAt(int index) {
            return rows.get(index);
        }
    }

    /**
     * A result as {@code name:line  text} with the match in bold, painted directly (HTML labels are far too slow for
     * hundreds of rows). Every row has the same height, so the list never measures them all.
     */
    private static final class ResultRenderer extends JComponent implements ListCellRenderer<Result> {
        private Result result;
        private boolean selected;
        private Color background;
        private Color foreground;

        @Override
        public Component getListCellRendererComponent(JList<? extends Result> list, Result value, int index,
                                                      boolean isSelected, boolean focus) {
            result = value;
            selected = isSelected;
            background = isSelected ? list.getSelectionBackground() : list.getBackground();
            foreground = isSelected ? list.getSelectionForeground() : list.getForeground();
            setFont(list.getFont());
            return this;
        }

        @Override
        public Dimension getPreferredSize() {
            return new Dimension(10, getFontMetrics(getFont()).getHeight() + 4);
        }

        @Override
        protected void paintComponent(Graphics g) {
            g.setColor(background);
            g.fillRect(0, 0, getWidth(), getHeight());
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            Font plain = getFont();
            Font bold = plain.deriveFont(Font.BOLD);
            Color grey = selected ? foreground : UIManager.getColor("Label.disabledForeground");
            int y = 2 + g2.getFontMetrics(plain).getAscent();
            int x = 8;
            if (result.line() == 0) {
                x = draw(g2, result.text(), plain, foreground, x, y) + 8;
                draw(g2, result.location(), plain, grey, x, y);
            } else {
                x = draw(g2, result.location() + ":" + result.line(), plain, grey, x, y) + 14;
                String text = result.text();
                int start = Math.min(result.start(), text.length());
                int end = Math.min(result.end(), text.length());
                int from = Math.max(0, start - 40);
                int to = Math.min(text.length(), Math.max(end, start) + 120);
                x = draw(g2, (from > 0 ? "…" : "") + text.substring(from, start), plain, foreground, x, y);
                x = draw(g2, text.substring(start, end), bold, foreground, x, y);
                draw(g2, text.substring(end, to) + (to < text.length() ? "…" : ""), plain, foreground, x, y);
            }
            g2.dispose();
        }

        private static int draw(Graphics2D g2, String text, Font font, Color color, int x, int y) {
            g2.setFont(font);
            g2.setColor(color);
            g2.drawString(text, x, y);
            return x + g2.getFontMetrics().stringWidth(text);
        }
    }
}
