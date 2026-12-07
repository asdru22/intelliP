package com.asdrucorp.intellip.ui.console;

import com.asdrucorp.intellip.gamelog.LogCategory;
import com.asdrucorp.intellip.presenter.ConsoleLine;
import com.asdrucorp.intellip.presenter.ConsoleView;
import com.asdrucorp.intellip.presenter.Theme;
import com.asdrucorp.intellip.ui.editor.EditorTheme;
import com.formdev.flatlaf.FlatClientProperties;
import com.formdev.flatlaf.icons.FlatSearchIcon;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Component;

import javax.swing.AbstractButton;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollBar;
import javax.swing.JScrollPane;
import javax.swing.JTextField;
import javax.swing.JTextPane;
import javax.swing.JToggleButton;
import javax.swing.JToolBar;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.text.AttributeSet;
import javax.swing.text.BadLocationException;
import javax.swing.text.DefaultCaret;
import javax.swing.text.DefaultStyledDocument;
import javax.swing.text.Position;
import javax.swing.text.SimpleAttributeSet;
import javax.swing.text.Style;
import javax.swing.text.StyleConstants;
import javax.swing.text.StyleContext;
import javax.swing.text.StyledDocument;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.Insets;
import java.awt.Point;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * The Minecraft log tool window at the bottom of the main window, like the Run window of JetBrains IDEs. Passive: it
 * shows the lines the presenter pushes and reports toggles, the filter text and link clicks.
 *
 * <p>The category toggles mirror the level filters of the Minecraft launcher's log window. The view keeps scrolling with
 * new output while it is scrolled to the end, and stays put once the user scrolls up.
 */
@Component
@Lazy
public final class ConsolePanel extends JPanel implements ConsoleView {

    /** Attribute key holding the {@link ConsoleLine.Link} a run of text belongs to. */
    private static final Object LINK = new Object() {
        @Override
        public String toString() {
            return "console-link";
        }
    };
    private static final Map<LogCategory, String> LABELS = Map.of(
            LogCategory.CHAT, "Chat", LogCategory.INFO, "Info", LogCategory.WARN, "Warnings",
            LogCategory.ERROR, "Errors", LogCategory.DEBUG, "Debug");

    private final JTextPane text = new JTextPane() {
        @Override
        public boolean getScrollableTracksViewportWidth() {
            // Without soft wrap, lines are as long as they are and the pane scrolls sideways.
            return softWrap.isSelected() || getParent() == null
                    || getUI().getPreferredSize(this).width <= getParent().getSize().width;
        }
    };
    private final JScrollPane scroll = new JScrollPane(text);
    private final JLabel sessionLabel = new JLabel();
    private final JTextField filter = new JTextField(16);
    private static final String RELOAD_DATA_TOOLTIP = "Reload data packs in Minecraft (/reload)";
    private static final String RELOAD_RESOURCES_TOOLTIP = "Reload resource packs in Minecraft (F3+T)";

    private final JToggleButton softWrap = new JToggleButton(ConsoleIcons.softWrap());
    private final JButton reloadDataPacks = new JButton(ConsoleIcons.reload());
    private final JButton reloadResourcePacks = new JButton(ConsoleIcons.reload());
    private final Map<LogCategory, JToggleButton> toggles = new EnumMap<>(LogCategory.class);
    private final Map<LogCategory, Integer> counts = new EnumMap<>(LogCategory.class);
    private final List<ConsoleLine> lines = new ArrayList<>();

    private EditorTheme.ConsoleColors colors = EditorTheme.consoleColors(Theme.DARCULA);
    private SessionState sessionState = SessionState.NONE;
    private Listener listener;
    private Runnable revealHandler = () -> { };
    private Runnable hideHandler = () -> { };

    public ConsolePanel() {
        super(new BorderLayout());
        add(createHeader(), BorderLayout.NORTH);

        text.setEditable(false);
        ((DefaultCaret) text.getCaret()).setUpdatePolicy(DefaultCaret.NEVER_UPDATE);
        text.setMargin(new Insets(4, 8, 4, 8));
        LinkMouse mouse = new LinkMouse();
        text.addMouseListener(mouse);
        text.addMouseMotionListener(mouse);
        scroll.setBorder(BorderFactory.createMatteBorder(1, 0, 0, 0, UIManager.getColor("Component.borderColor")));
        add(scroll, BorderLayout.CENTER);
        setPreferredSize(new Dimension(800, 240));
        setMinimumSize(new Dimension(200, 80));
    }

    private JComponent createHeader() {
        JPanel header = new JPanel(new BorderLayout(8, 0));
        header.setBorder(BorderFactory.createEmptyBorder(2, 10, 2, 4));

        JPanel left = new JPanel();
        left.setOpaque(false);
        left.setLayout(new BoxLayout(left, BoxLayout.X_AXIS));
        JLabel title = new JLabel("Minecraft Log");
        title.setFont(title.getFont().deriveFont(Font.BOLD));
        left.add(title);
        left.add(Box.createHorizontalStrut(12));
        sessionLabel.setIcon(ConsoleIcons.dot(this::sessionColor));
        sessionLabel.setForeground(UIManager.getColor("Label.disabledForeground"));
        left.add(sessionLabel);
        header.add(left, BorderLayout.CENTER);

        JToolBar toolbar = new JToolBar();
        toolbar.setFloatable(false);
        toolbar.setOpaque(false);
        toolbar.setBorder(BorderFactory.createEmptyBorder());
        reloadDataPacks.setText("/reload");
        toolbar.add(toolButton(reloadDataPacks, RELOAD_DATA_TOOLTIP, () -> {
            if (listener != null) {
                listener.onReloadDataPacks();
            }
        }));
        reloadResourcePacks.setText("F3+T");
        toolbar.add(toolButton(reloadResourcePacks, RELOAD_RESOURCES_TOOLTIP, () -> {
            if (listener != null) {
                listener.onReloadResourcePacks();
            }
        }));
        setReloadsEnabled(false, "Minecraft is not running");
        toolbar.addSeparator();
        for (LogCategory category : LogCategory.values()) {
            JToggleButton toggle = new JToggleButton(LABELS.get(category), ConsoleIcons.dot(() -> categoryColor(category)));
            toggle.setToolTipText("Show " + LABELS.get(category).toLowerCase(Locale.ROOT));
            toggle.setFocusable(false);
            toggle.putClientProperty(FlatClientProperties.BUTTON_TYPE, FlatClientProperties.BUTTON_TYPE_TOOLBAR_BUTTON);
            toggle.addActionListener(_ -> {
                if (listener != null) {
                    listener.onCategoryToggled(category, toggle.isSelected());
                }
            });
            toggles.put(category, toggle);
            toolbar.add(toggle);
        }
        toolbar.addSeparator();

        filter.putClientProperty(FlatClientProperties.PLACEHOLDER_TEXT, "Filter");
        filter.putClientProperty(FlatClientProperties.TEXT_FIELD_LEADING_ICON, new FlatSearchIcon());
        filter.putClientProperty(FlatClientProperties.TEXT_FIELD_SHOW_CLEAR_BUTTON, true);
        filter.setMaximumSize(new Dimension(220, filter.getPreferredSize().height));
        filter.getDocument().addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(DocumentEvent e) {
                filterChanged();
            }

            @Override
            public void removeUpdate(DocumentEvent e) {
                filterChanged();
            }

            @Override
            public void changedUpdate(DocumentEvent e) {
                filterChanged();
            }
        });
        toolbar.add(filter);
        toolbar.addSeparator();

        toolbar.add(toolButton(softWrap, "Soft-Wrap", () -> {
            text.revalidate();
            text.repaint();
        }));
        toolbar.add(toolButton(new JButton(ConsoleIcons.scrollToEnd()), "Scroll to End", this::scrollToEnd));
        toolbar.add(toolButton(new JButton(ConsoleIcons.clear()), "Clear All", () -> {
            if (listener != null) {
                listener.onClearRequested();
            }
        }));
        toolbar.add(toolButton(new JButton(ConsoleIcons.hide()), "Hide", () -> hideHandler.run()));
        header.add(toolbar, BorderLayout.EAST);
        return header;
    }

    private static AbstractButton toolButton(AbstractButton button, String tooltip, Runnable action) {
        button.setToolTipText(tooltip);
        button.setFocusable(false);
        button.putClientProperty(FlatClientProperties.BUTTON_TYPE, FlatClientProperties.BUTTON_TYPE_TOOLBAR_BUTTON);
        button.addActionListener(_ -> action.run());
        return button;
    }

    private void filterChanged() {
        if (listener != null) {
            listener.onFilterChanged(filter.getText());
        }
    }

    /** What {@link #reveal} and the Hide button do: the main window owns the split this panel sits in. */
    public void setVisibilityHandlers(Runnable reveal, Runnable hide) {
        this.revealHandler = reveal;
        this.hideHandler = hide;
    }

    public void applyTheme(Theme theme) {
        colors = EditorTheme.consoleColors(theme);
        text.setFont(EditorTheme.editorFont().deriveFont(13f));
        text.setBackground(colors.background());
        text.setForeground(colors.foreground());
        text.setSelectionColor(colors.selection());
        text.setSelectedTextColor(null);
        text.setCaretColor(colors.foreground());
        scroll.getViewport().setBackground(colors.background());
        scroll.setBorder(BorderFactory.createMatteBorder(1, 0, 0, 0, UIManager.getColor("Component.borderColor")));
        sessionLabel.setForeground(UIManager.getColor("Label.disabledForeground"));
        redraw();
    }

    @Override
    public void setListener(Listener listener) {
        this.listener = listener;
    }

    @Override
    public void setShownCategories(Set<LogCategory> shown) {
        toggles.forEach((category, toggle) -> toggle.setSelected(shown.contains(category)));
    }

    @Override
    public void setCounts(Map<LogCategory, Integer> newCounts) {
        counts.clear();
        counts.putAll(newCounts);
        toggles.forEach((category, toggle) -> {
            int count = counts.getOrDefault(category, 0);
            toggle.setText(count == 0 ? LABELS.get(category) : LABELS.get(category) + " " + count);
        });
    }

    @Override
    public void setSession(SessionState state, String description) {
        sessionState = state;
        sessionLabel.setText(description);
        sessionLabel.setToolTipText(description);
        sessionLabel.repaint();
    }

    @Override
    public void setReloadsEnabled(boolean enabled, String reason) {
        reloadDataPacks.setEnabled(enabled);
        reloadResourcePacks.setEnabled(enabled);
        reloadDataPacks.setToolTipText(enabled ? RELOAD_DATA_TOOLTIP : RELOAD_DATA_TOOLTIP + ": " + reason);
        reloadResourcePacks.setToolTipText(enabled ? RELOAD_RESOURCES_TOOLTIP : RELOAD_RESOURCES_TOOLTIP + ": " + reason);
    }

    @Override
    public void setLines(List<ConsoleLine> newLines) {
        lines.clear();
        lines.addAll(newLines);
        redraw();
        scrollToEnd();
    }

    @Override
    public void appendLines(List<ConsoleLine> newLines) {
        boolean atEnd = atEnd();
        lines.addAll(newLines);
        StyledDocument doc = text.getStyledDocument();
        for (ConsoleLine line : newLines) {
            insert(doc, line);
        }
        if (atEnd) {
            scrollToEnd();
        }
    }

    @Override
    public void reveal() {
        revealHandler.run();
    }

    /**
     * Shows {@link #lines} from scratch. The text is built in a document no view listens to, then swapped in: inserting
     * thousands of lines into the shown document lays the pane out again after every insert.
     */
    private void redraw() {
        DefaultStyledDocument doc = new DefaultStyledDocument();
        // The pane's font and colour, which its UI keeps in the shown document's default style.
        Style base = doc.getStyle(StyleContext.DEFAULT_STYLE);
        StyleConstants.setFontFamily(base, text.getFont().getFamily());
        StyleConstants.setFontSize(base, text.getFont().getSize());
        StyleConstants.setForeground(base, text.getForeground());
        for (ConsoleLine line : lines) {
            insert(doc, line);
        }
        text.setStyledDocument(doc);
    }

    private void insert(StyledDocument doc, ConsoleLine line) {
        try {
            if (doc.getLength() > 0) {
                doc.insertString(doc.getLength(), "\n", null);
            }
            if (!line.time().isEmpty()) {
                doc.insertString(doc.getLength(), "[" + line.time() + "] ", style(colors.dim(), false));
            }
            if (!line.source().isEmpty()) {
                doc.insertString(doc.getLength(), "[" + line.source() + "] ", style(colors.dim(), false));
            }
            int start = doc.getLength();
            SimpleAttributeSet body = style(categoryColor(line.category()), line.category() == LogCategory.DEBUG);
            doc.insertString(start, line.text(), body);
            for (ConsoleLine.Link link : line.links()) {
                SimpleAttributeSet linkStyle = new SimpleAttributeSet(body);
                StyleConstants.setForeground(linkStyle, colors.link());
                StyleConstants.setUnderline(linkStyle, true);
                linkStyle.addAttribute(LINK, link);
                doc.setCharacterAttributes(start + link.start(), link.end() - link.start(), linkStyle, true);
            }
        } catch (BadLocationException e) {
            throw new IllegalStateException(e);
        }
    }

    private static SimpleAttributeSet style(Color color, boolean italic) {
        SimpleAttributeSet set = new SimpleAttributeSet();
        StyleConstants.setForeground(set, color);
        StyleConstants.setItalic(set, italic);
        return set;
    }

    private Color categoryColor(LogCategory category) {
        return switch (category) {
            case CHAT -> colors.chat();
            case INFO -> colors.foreground();
            case WARN -> colors.warning();
            case ERROR -> colors.error();
            case DEBUG -> colors.dim();
        };
    }

    private Color sessionColor() {
        return switch (sessionState) {
            case RUNNING -> color("Actions.Green", new Color(0x59A869));
            case ENDED -> color("Actions.Grey", Color.GRAY);
            case NONE -> color("Label.disabledForeground", Color.GRAY);
        };
    }

    private static Color color(String key, Color fallback) {
        Color color = UIManager.getColor(key);
        return color == null ? fallback : color;
    }

    private boolean atEnd() {
        JScrollBar bar = scroll.getVerticalScrollBar();
        return bar.getValue() + bar.getVisibleAmount() >= bar.getMaximum() - 8;
    }

    private void scrollToEnd() {
        // After the pending layout, so the maximum includes the new text.
        SwingUtilities.invokeLater(() -> {
            JScrollBar bar = scroll.getVerticalScrollBar();
            bar.setValue(bar.getMaximum());
        });
    }

    /** The link under a point of the text pane, if any. */
    private ConsoleLine.Link linkAt(Point point) {
        Position.Bias[] bias = new Position.Bias[1];
        int offset = text.getUI().viewToModel2D(text, point, bias);
        if (offset < 0) {
            return null;
        }
        // A point on the right half of a character reports the offset after it, with a backward bias.
        int character = bias[0] == Position.Bias.Backward && offset > 0 ? offset - 1 : offset;
        AttributeSet attributes = text.getStyledDocument().getCharacterElement(character).getAttributes();
        return attributes.getAttribute(LINK) instanceof ConsoleLine.Link link ? link : null;
    }

    private final class LinkMouse extends MouseAdapter {
        @Override
        public void mouseMoved(MouseEvent e) {
            ConsoleLine.Link link = linkAt(e.getPoint());
            text.setCursor(link == null ? Cursor.getPredefinedCursor(Cursor.TEXT_CURSOR) : Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            text.setToolTipText(link == null ? null : "Open " + link.dataPath() + (link.line() > 0 ? " at line " + link.line() : ""));
        }

        @Override
        public void mouseClicked(MouseEvent e) {
            if (!SwingUtilities.isLeftMouseButton(e) || e.getClickCount() != 1 || text.getSelectionStart() != text.getSelectionEnd()) {
                return;
            }
            ConsoleLine.Link link = linkAt(e.getPoint());
            if (link != null && listener != null) {
                listener.onLinkActivated(link);
            }
        }
    }
}
