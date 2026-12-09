package com.asdrucorp.intellip.ui.editor;

import com.asdrucorp.intellip.presenter.EditorTabsView;
import com.asdrucorp.intellip.presenter.EditorView;
import com.asdrucorp.intellip.presenter.PixelEditorView;
import com.asdrucorp.intellip.presenter.SoundView;
import com.asdrucorp.intellip.presenter.StructureView;
import com.asdrucorp.intellip.presenter.TabView;
import com.asdrucorp.intellip.presenter.Theme;
import com.asdrucorp.intellip.settings.KeyAction;
import com.asdrucorp.intellip.ui.KeyBindings;
import com.asdrucorp.intellip.ui.explorer.FileTypeIcons;
import com.asdrucorp.intellip.ui.pixelart.PixelEditorPanel;
import com.asdrucorp.intellip.ui.sound.SoundPanel;
import com.asdrucorp.intellip.ui.structure.StructurePanel;
import com.formdev.flatlaf.FlatClientProperties;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Component;

import javax.swing.BorderFactory;
import javax.swing.BoxLayout;
import javax.swing.Icon;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JMenuItem;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JTabbedPane;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import java.awt.AWTEvent;
import java.awt.CardLayout;
import java.awt.Color;
import java.awt.EventQueue;
import java.awt.GridBagLayout;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.MouseMotionAdapter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * The editor area: a JetBrains-style tab strip ({@link #tabStrip()}, laid out by the frame above the editors) and one
 * {@link EditorPanel} (or {@link PixelEditorPanel} for images) per tab, of which the selected one shows. The tabs carry no content of their own, so the frame can
 * put misode next to the editors and keep it across tab switches. Passive: tab clicks, close buttons, middle clicks and
 * the tab menu go to the listener; the presenter decides which tabs exist and which is selected.
 *
 * <p>After the editors the strip can hold <em>pages</em> ({@link #openPage}), tabs such as Settings that show no editor:
 * the frame lays out their content when told through {@link #setPageHandler}. Pages are never reported to the listener;
 * the presenter's active tab stays the last editor shown.
 */
@Component
@Lazy
public final class EditorTabsPanel extends JPanel implements EditorTabsView {

    private static final String EMPTY = "empty";

    private final CardLayout cards = new CardLayout();
    private final JTabbedPane strip = new JTabbedPane();
    /** The tabs' contents in tab order: {@link EditorPanel}s and {@link PixelEditorPanel}s. */
    private final List<JComponent> editors = new ArrayList<>();
    /** The pages' keys in tab order, after the editors. */
    private final List<String> pages = new ArrayList<>();
    /** The page whose tab is selected, or null when an editor shows. */
    private String shownPage;
    /** The editor shown last, shown again when a page closes. */
    private JComponent lastEditor;
    private Consumer<String> pageHandler = _ -> { };
    private final JPanel empty = new JPanel(new GridBagLayout());
    private final JLabel emptyTitle = new JLabel("No files are open");
    private final JLabel emptyHint = new JLabel("Open a file from the Project view (Alt+1)");
    private Theme theme;
    private int created;
    /** Set while the presenter changes the tabs, whose selection events are not the user's. */
    private boolean updating;

    private Listener listener = new Listener() {
        @Override
        public void onTabSelected(TabView tab) {
        }

        @Override
        public void onTabCloseRequested(TabView tab) {
        }

        @Override
        public void onCloseOthersRequested(TabView tab) {
        }

        @Override
        public void onCloseAllRequested() {
        }

        @Override
        public void onTabMoved(TabView tab, int index) {
        }

        @Override
        public void onNewFileRequested(TabView tab) {
        }
    };
    /** The editor whose tab the user is dragging, or null. */
    private JComponent dragged;

    public EditorTabsPanel() {
        setLayout(cards);
        JPanel message = new JPanel();
        message.setOpaque(false);
        message.setLayout(new BoxLayout(message, BoxLayout.Y_AXIS));
        emptyTitle.putClientProperty(FlatClientProperties.STYLE_CLASS, "h3");
        emptyTitle.setAlignmentX(CENTER_ALIGNMENT);
        emptyHint.setAlignmentX(CENTER_ALIGNMENT);
        emptyHint.setBorder(BorderFactory.createEmptyBorder(8, 0, 0, 0));
        message.add(emptyTitle);
        message.add(emptyHint);
        empty.add(message);
        add(empty, EMPTY);

        strip.setTabLayoutPolicy(JTabbedPane.SCROLL_TAB_LAYOUT);
        strip.setFocusable(false);
        strip.putClientProperty(FlatClientProperties.TABBED_PANE_TAB_TYPE, FlatClientProperties.TABBED_PANE_TAB_TYPE_UNDERLINED);
        strip.putClientProperty(FlatClientProperties.TABBED_PANE_SHOW_CONTENT_SEPARATOR, true);
        strip.putClientProperty(FlatClientProperties.TABBED_PANE_TAB_CLOSABLE, true);
        strip.putClientProperty(FlatClientProperties.TABBED_PANE_TAB_CLOSE_TOOLTIPTEXT, "Close. Alt-Click to Close Others");
        strip.putClientProperty(FlatClientProperties.TABBED_PANE_TAB_CLOSE_CALLBACK,
                (BiConsumer<JTabbedPane, Integer>) (pane, index) -> {
                    AWTEvent event = EventQueue.getCurrentEvent();
                    if (isPage(index)) {
                        closePage(pageAt(index));
                    } else if (event instanceof MouseEvent mouse && mouse.isAltDown()) {
                        listener.onCloseOthersRequested(tab(index));
                    } else {
                        listener.onTabCloseRequested(tab(index));
                    }
                });
        strip.addChangeListener(_ -> {
            int index = strip.getSelectedIndex();
            if (updating || index < 0) {
                return;
            }
            if (isPage(index)) {
                showPage(pageAt(index));
                return;
            }
            JComponent editor = editors.get(index);
            show(editor);
            listener.onTabSelected((TabView) editor);
            SwingUtilities.invokeLater(editor::requestFocusInWindow);
        });
        strip.addMouseListener(new MouseAdapter() {
            @Override
            public void mousePressed(MouseEvent e) {
                if (!popup(e) && SwingUtilities.isLeftMouseButton(e)) {
                    int index = strip.indexAtLocation(e.getX(), e.getY());
                    dragged = index >= 0 && !isPage(index) ? editors.get(index) : null;
                }
            }

            @Override
            public void mouseReleased(MouseEvent e) {
                dragged = null;
                if (popup(e)) {
                    return;
                }
                int index = strip.indexAtLocation(e.getX(), e.getY());
                if (SwingUtilities.isMiddleMouseButton(e) && index >= 0) {
                    if (isPage(index)) {
                        closePage(pageAt(index));
                    } else {
                        listener.onTabCloseRequested(tab(index));
                    }
                }
            }
        });
        strip.addMouseMotionListener(new MouseMotionAdapter() {
            @Override
            public void mouseDragged(MouseEvent e) {
                drag(e);
            }
        });
    }

    /** Moves the dragged editor's tab to the editor tab under the mouse. Pages stay after the editors. */
    private void drag(MouseEvent e) {
        JComponent editor = dragged;
        int target = strip.indexAtLocation(e.getX(), e.getY());
        int from = editors.indexOf(editor);
        if (editor == null || from < 0 || target < 0 || target >= editors.size() || target == from) {
            return;
        }
        String title = strip.getTitleAt(from);
        Icon icon = strip.getIconAt(from);
        String tooltip = strip.getToolTipTextAt(from);
        Color foreground = strip.getForegroundAt(from);
        updating = true;
        try {
            strip.removeTabAt(from);
            strip.insertTab(title, icon, null, tooltip, target);
            strip.setForegroundAt(target, foreground == strip.getForeground() ? null : foreground);
            strip.setSelectedIndex(target);
        } finally {
            updating = false;
        }
        editors.remove(from);
        editors.add(target, editor);
        listener.onTabMoved((TabView) editor, target);
    }

    /** Shows the tab menu (Close, Close Other Tabs, Close All Tabs, New File) for a popup trigger on a tab. */
    private boolean popup(MouseEvent e) {
        int index = strip.indexAtLocation(e.getX(), e.getY());
        if (!e.isPopupTrigger() || index < 0) {
            return false;
        }
        if (isPage(index)) {
            String page = pageAt(index);
            JPopupMenu menu = new JPopupMenu();
            JMenuItem close = new JMenuItem("Close");
            close.setAccelerator(KeyBindings.stroke(KeyAction.CLOSE_TAB));
            close.addActionListener(_ -> closePage(page));
            menu.add(close);
            menu.show(strip, e.getX(), e.getY());
            return true;
        }
        TabView editor = tab(index);
        JPopupMenu menu = new JPopupMenu();
        JMenuItem close = new JMenuItem("Close");
        close.setAccelerator(KeyBindings.stroke(KeyAction.CLOSE_TAB));
        close.addActionListener(_ -> listener.onTabCloseRequested(editor));
        JMenuItem others = new JMenuItem("Close Other Tabs");
        others.setEnabled(editors.size() > 1);
        others.addActionListener(_ -> listener.onCloseOthersRequested(editor));
        JMenuItem all = new JMenuItem("Close All Tabs");
        all.addActionListener(_ -> listener.onCloseAllRequested());
        JMenuItem newFile = new JMenuItem("New File…");
        newFile.addActionListener(_ -> listener.onNewFileRequested(editor));
        menu.add(close);
        menu.add(others);
        menu.add(all);
        menu.addSeparator();
        menu.add(newFile);
        menu.show(strip, e.getX(), e.getY());
        return true;
    }

    /** The tab strip, laid out by the frame above the editor area. */
    public JComponent tabStrip() {
        return strip;
    }

    /** Asks to close the selected tab (Ctrl+F4). */
    public void closeSelected() {
        int index = strip.getSelectedIndex();
        if (index >= 0 && isPage(index)) {
            closePage(pageAt(index));
        } else if (index >= 0) {
            listener.onTabCloseRequested(tab(index));
        }
    }

    /** Selects the tab {@code delta} places right of the selected one, wrapping around (Alt+Right / Alt+Left). */
    public void selectAdjacent(int delta) {
        int count = strip.getTabCount();
        int index = strip.getSelectedIndex();
        if (count > 1 && index >= 0) {
            strip.setSelectedIndex(Math.floorMod(index + delta, count));
        }
    }

    @Override
    public void setListener(Listener listener) {
        this.listener = listener;
    }

    /** The content of each kind of tab, by the type the presenter asks for. A new kind of tab adds its panel here. */
    private static final Map<Class<? extends TabView>, Supplier<? extends JComponent>> CONTENTS = Map.of(
            EditorView.class, EditorPanel::new,
            PixelEditorView.class, PixelEditorPanel::new,
            SoundView.class, SoundPanel::new,
            StructureView.class, StructurePanel::new);

    @Override
    public <V extends TabView> V addTab(int index, String name, String tooltip, Class<V> type) {
        Supplier<? extends JComponent> content = CONTENTS.get(type);
        if (content == null) {
            throw new IllegalArgumentException("No tab content for " + type.getSimpleName());
        }
        JComponent editor = content.get();
        V tab = type.cast(editor);
        insert(index, editor, tab, name, tooltip);
        return tab;
    }

    private void insert(int index, JComponent editor, TabView tab, String name, String tooltip) {
        editor.setName("editor-" + ++created);
        if (theme != null) {
            tab.applyTheme(theme);
        }
        add(editor, editor.getName());
        editors.add(index, editor);
        updating = true;
        try {
            strip.insertTab(name, FileTypeIcons.forName(name), null, tooltip, index);
        } finally {
            updating = false;
        }
    }

    private TabView tab(int index) {
        return (TabView) editors.get(index);
    }

    private int indexOf(TabView editor) {
        return editor instanceof JComponent component ? editors.indexOf(component) : -1;
    }

    @Override
    public void setTab(TabView editor, String name, String tooltip, boolean deleted) {
        int index = indexOf(editor);
        if (index < 0) {
            return;
        }
        strip.setTitleAt(index, deleted ? name + " (deleted)" : name);
        strip.setIconAt(index, FileTypeIcons.forName(name));
        strip.setToolTipTextAt(index, deleted && tooltip != null ? tooltip + " (deleted)" : tooltip);
        strip.setForegroundAt(index, deleted ? UIManager.getColor("Label.disabledForeground") : null);
    }

    @Override
    public void selectTab(TabView editor) {
        int index = indexOf(editor);
        if (index < 0) {
            return;
        }
        updating = true;
        try {
            strip.setSelectedIndex(index);
        } finally {
            updating = false;
        }
        show(editors.get(index));
    }

    @Override
    public void closeTab(TabView editor) {
        int index = indexOf(editor);
        if (index < 0) {
            return;
        }
        JComponent panel = editors.remove(index);
        if (panel == lastEditor) {
            lastEditor = null;
        }
        updating = true;
        try {
            strip.removeTabAt(index);
        } finally {
            updating = false;
        }
        remove(panel);
        if (panel instanceof EditorPanel text) {
            text.dispose();
        } else if (panel instanceof PixelEditorPanel image) {
            image.dispose();
        } else if (panel instanceof SoundPanel player) {
            player.dispose();
        }
        if (editors.isEmpty()) {
            cards.show(this, EMPTY);
        }
        revalidate();
        repaint();
    }

    private void show(JComponent editor) {
        lastEditor = editor;
        cards.show(this, editor.getName());
        if (shownPage != null) {
            shownPage = null;
            pageHandler.accept(null);
        }
    }

    private boolean isPage(int index) {
        return index >= editors.size();
    }

    private String pageAt(int index) {
        return pages.get(index - editors.size());
    }

    /** Told the key of the page to show when a page's tab is selected, and {@code null} when an editor shows again. */
    public void setPageHandler(Consumer<String> handler) {
        this.pageHandler = handler;
    }

    /** Adds a page's tab after the editors, or finds it, and selects it. */
    public void openPage(String key, String title, Icon icon) {
        updating = true;
        try {
            if (!pages.contains(key)) {
                pages.add(key);
                strip.addTab(title, icon, null);
            }
            strip.setSelectedIndex(editors.size() + pages.indexOf(key));
        } finally {
            updating = false;
        }
        showPage(key);
    }

    private void showPage(String key) {
        if (!key.equals(shownPage)) {
            shownPage = key;
            pageHandler.accept(key);
        }
    }

    /** Removes a page's tab; if it was showing, the editor shown last shows again. */
    public void closePage(String key) {
        int page = pages.indexOf(key);
        if (page < 0) {
            return;
        }
        updating = true;
        try {
            strip.removeTabAt(editors.size() + page);
        } finally {
            updating = false;
        }
        pages.remove(page);
        if (!key.equals(shownPage)) {
            return;
        }
        if (lastEditor != null) {
            selectTab((TabView) lastEditor);
        } else if (!pages.isEmpty()) {
            openPage(pages.getLast(), null, null);
        } else {
            shownPage = null;
            pageHandler.accept(null);
        }
    }

    /** Shows the editor shown last again if a page is showing. */
    public void showEditor() {
        if (shownPage != null && lastEditor != null) {
            selectTab((TabView) lastEditor);
        }
    }

    /** Colors every editor, and the ones opened later, for {@code newTheme}. */
    public void applyTheme(Theme newTheme) {
        theme = newTheme;
        editors.forEach(editor -> ((TabView) editor).applyTheme(newTheme));
        empty.setBackground(EditorTheme.background(newTheme));
        emptyTitle.setForeground(EditorTheme.dimForeground(newTheme));
        emptyHint.setForeground(EditorTheme.dimForeground(newTheme));
    }

    /** Focuses the selected tab's editor. */
    @Override
    public boolean requestFocusInWindow() {
        int index = strip.getSelectedIndex();
        return index >= 0 && !isPage(index) && editors.get(index).requestFocusInWindow();
    }
}
