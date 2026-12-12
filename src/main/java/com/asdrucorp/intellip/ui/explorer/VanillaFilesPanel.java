package com.asdrucorp.intellip.ui.explorer;

import com.asdrucorp.intellip.minecraft.VanillaFiles;
import com.asdrucorp.intellip.presenter.VanillaView;
import com.formdev.flatlaf.FlatClientProperties;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Component;

import javax.swing.AbstractAction;
import javax.swing.BorderFactory;
import javax.swing.DefaultListCellRenderer;
import javax.swing.DefaultListModel;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JMenuItem;
import javax.swing.JOptionPane;
import javax.swing.JPopupMenu;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextField;
import javax.swing.JToolBar;
import javax.swing.JTree;
import javax.swing.KeyStroke;
import javax.swing.ListSelectionModel;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import javax.swing.ToolTipManager;
import javax.swing.UIManager;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.event.TreeExpansionEvent;
import javax.swing.event.TreeWillExpandListener;
import javax.swing.tree.DefaultMutableTreeNode;
import javax.swing.tree.DefaultTreeCellRenderer;
import javax.swing.tree.DefaultTreeModel;
import javax.swing.tree.TreePath;
import javax.swing.tree.TreeSelectionModel;
import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.Rectangle;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * The Vanilla Files tool window, stacked below the project tree: the active Minecraft version's vanilla packs as a
 * read-only tree that loads one folder at a time, with a filter that lists matching files instead. Looks like the
 * project tree (same folder icons, no expand arrows: a click on a folder's row opens or closes it). Passive: expanding,
 * filtering and opening go to the {@link Listener}.
 */
@Component
@Lazy
public final class VanillaFilesPanel extends JPanel implements VanillaView {

    private static final String EMPTY_CARD = "empty";
    private static final String TREE_CARD = "tree";
    private static final String RESULTS_CARD = "results";

    /** A row of the tree. {@code toString} is the label. */
    private static final class Node extends DefaultMutableTreeNode {
        final String path;
        final String name;
        final boolean folder;
        final boolean loading;

        Node(String path, String name, boolean folder, boolean loading) {
            super(null, folder);
            this.path = path;
            this.name = name;
            this.folder = folder;
            this.loading = loading;
        }

        static Node loadingRow() {
            return new Node(null, "Loading…", false, true);
        }

        boolean hasLoadingChild() {
            return getChildCount() > 0 && ((Node) getChildAt(0)).loading;
        }

        @Override
        public String toString() {
            return name;
        }
    }

    private final JLabel title = new JLabel("Vanilla Files");
    private final JLabel version = new JLabel();
    private final JTextField filter = new JTextField();
    private final CardLayout cards = new CardLayout();
    private final JPanel body = new JPanel(cards);
    private final JLabel emptyMessage = new JLabel();
    private final DefaultTreeModel model = new DefaultTreeModel(null, true);
    private final HandlelessTree tree = new HandlelessTree(model);
    private final Map<String, Node> nodes = new HashMap<>();
    private final DefaultListModel<VanillaFiles.Entry> results = new DefaultListModel<>();
    private final JList<VanillaFiles.Entry> resultList = new JList<>(results);
    private final JLabel summary = new JLabel();
    private Listener listener;
    private boolean silentExpand;

    public VanillaFilesPanel() {
        super(new BorderLayout());
        JPanel top = new JPanel(new BorderLayout());
        top.add(createHeader(), BorderLayout.NORTH);
        filter.putClientProperty(FlatClientProperties.PLACEHOLDER_TEXT, "Filter by name or path");
        filter.putClientProperty(FlatClientProperties.TEXT_FIELD_SHOW_CLEAR_BUTTON, true);
        JPanel filterRow = new JPanel(new BorderLayout());
        filterRow.setBorder(BorderFactory.createEmptyBorder(0, 6, 4, 6));
        filterRow.add(filter);
        top.add(filterRow, BorderLayout.SOUTH);
        add(top, BorderLayout.NORTH);

        emptyMessage.setHorizontalAlignment(SwingConstants.CENTER);
        emptyMessage.setVerticalAlignment(SwingConstants.TOP);
        emptyMessage.setBorder(BorderFactory.createEmptyBorder(16, 12, 12, 12));
        emptyMessage.setForeground(UIManager.getColor("Label.disabledForeground"));
        body.add(emptyMessage, EMPTY_CARD);
        body.add(createTree(), TREE_CARD);
        body.add(createResults(), RESULTS_CARD);
        add(body, BorderLayout.CENTER);
        filter.setEnabled(false);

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
        bind(filter, KeyStroke.getKeyStroke(KeyEvent.VK_DOWN, 0), "intellip.toResults", () -> {
            if (!results.isEmpty() && resultList.isShowing()) {
                resultList.setSelectedIndex(0);
                resultList.requestFocusInWindow();
            }
        });
        bind(filter, KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0), "intellip.openFirst", () -> {
            if (!results.isEmpty() && resultList.isShowing()) {
                fire(l -> l.onOpenRequested(results.get(0).path()));
            }
        });
        bind(filter, KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), "intellip.clearFilter", () -> filter.setText(""));
        setPreferredSize(new Dimension(260, 260));
        cards.show(body, EMPTY_CARD);
    }

    private JComponent createHeader() {
        JPanel header = new JPanel(new BorderLayout(6, 0));
        header.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(1, 0, 0, 0, UIManager.getColor("Component.borderColor")),
                BorderFactory.createEmptyBorder(2, 10, 2, 4)));
        title.setFont(title.getFont().deriveFont(Font.BOLD));
        version.setForeground(UIManager.getColor("Label.disabledForeground"));
        JPanel labels = new JPanel(new BorderLayout(8, 0));
        labels.setOpaque(false);
        labels.add(title, BorderLayout.WEST);
        labels.add(version, BorderLayout.CENTER);
        header.add(labels, BorderLayout.CENTER);

        JToolBar toolbar = new JToolBar();
        toolbar.setFloatable(false);
        toolbar.setOpaque(false);
        toolbar.setBorder(BorderFactory.createEmptyBorder());
        JButton collapse = new JButton(ExplorerIcons.collapseAll());
        collapse.setToolTipText("Collapse All");
        collapse.setFocusable(false);
        collapse.putClientProperty(FlatClientProperties.BUTTON_TYPE, FlatClientProperties.BUTTON_TYPE_TOOLBAR_BUTTON);
        collapse.addActionListener(_ -> collapseAll());
        toolbar.add(collapse);
        JButton hide = new JButton(ExplorerIcons.hide());
        hide.setToolTipText("Hide");
        hide.setFocusable(false);
        hide.putClientProperty(FlatClientProperties.BUTTON_TYPE, FlatClientProperties.BUTTON_TYPE_TOOLBAR_BUTTON);
        hide.addActionListener(_ -> hideHandler.run());
        toolbar.add(hide);
        header.add(toolbar, BorderLayout.EAST);
        return header;
    }

    private JComponent createTree() {
        tree.setIndent(18);
        tree.setRootVisible(false);
        tree.setShowsRootHandles(false);
        tree.setToggleClickCount(0);
        tree.setEditable(false);
        tree.getSelectionModel().setSelectionMode(TreeSelectionModel.SINGLE_TREE_SELECTION);
        tree.setCellRenderer(new Renderer());
        ToolTipManager.sharedInstance().registerComponent(tree);
        tree.addTreeWillExpandListener(new TreeWillExpandListener() {
            @Override
            public void treeWillExpand(TreeExpansionEvent event) {
                Node node = (Node) event.getPath().getLastPathComponent();
                if (!silentExpand && node.hasLoadingChild()) {
                    fire(l -> l.onExpanded(node.path));
                }
            }

            @Override
            public void treeWillCollapse(TreeExpansionEvent event) {
            }
        });
        bind(tree, KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0), "intellip.open", () -> {
            TreePath selected = tree.getSelectionPath();
            if (selected != null) {
                activate((Node) selected.getLastPathComponent());
            }
        });
        tree.addMouseListener(new MouseAdapter() {
            @Override
            public void mousePressed(MouseEvent e) {
                treePopup(e);
            }

            @Override
            public void mouseReleased(MouseEvent e) {
                treePopup(e);
            }

            @Override
            public void mouseClicked(MouseEvent e) {
                if (!SwingUtilities.isLeftMouseButton(e) || e.getClickCount() != 1) {
                    return;
                }
                int row = tree.getClosestRowForLocation(e.getX(), e.getY());
                Rectangle bounds = row < 0 ? null : tree.getRowBounds(row);
                if (bounds == null || e.getY() < bounds.y || e.getY() >= bounds.y + bounds.height) {
                    return;
                }
                activate((Node) tree.getPathForRow(row).getLastPathComponent());
            }
        });
        JScrollPane scroll = new JScrollPane(tree);
        scroll.setBorder(BorderFactory.createEmptyBorder());
        return scroll;
    }

    private JComponent createResults() {
        resultList.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        resultList.setCellRenderer(new ResultRenderer());
        ToolTipManager.sharedInstance().registerComponent(resultList);
        bind(resultList, KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0), "intellip.open", () -> {
            VanillaFiles.Entry selected = resultList.getSelectedValue();
            if (selected != null) {
                fire(l -> l.onOpenRequested(selected.path()));
            }
        });
        resultList.addMouseListener(new MouseAdapter() {
            @Override
            public void mousePressed(MouseEvent e) {
                resultPopup(e);
            }

            @Override
            public void mouseReleased(MouseEvent e) {
                resultPopup(e);
            }

            @Override
            public void mouseClicked(MouseEvent e) {
                int index = resultList.locationToIndex(e.getPoint());
                if (SwingUtilities.isLeftMouseButton(e) && e.getClickCount() == 1 && index >= 0
                        && resultList.getCellBounds(index, index).contains(e.getPoint())) {
                    String path = results.get(index).path();
                    fire(l -> l.onOpenRequested(path));
                }
            }
        });
        summary.setForeground(UIManager.getColor("Label.disabledForeground"));
        summary.setBorder(BorderFactory.createEmptyBorder(2, 10, 2, 10));
        JScrollPane scroll = new JScrollPane(resultList);
        scroll.setBorder(BorderFactory.createEmptyBorder());
        JPanel panel = new JPanel(new BorderLayout());
        panel.add(summary, BorderLayout.NORTH);
        panel.add(scroll, BorderLayout.CENTER);
        return panel;
    }

    private void treePopup(MouseEvent e) {
        if (!e.isPopupTrigger()) {
            return;
        }
        int row = tree.getRowForLocation(e.getX(), e.getY());
        if (row < 0) {
            return;
        }
        tree.setSelectionRow(row);
        Node node = (Node) tree.getPathForRow(row).getLastPathComponent();
        if (!node.loading && node.path != null) {
            showMenu(e, node.path, node.folder);
        }
    }

    private void resultPopup(MouseEvent e) {
        if (!e.isPopupTrigger()) {
            return;
        }
        int index = resultList.locationToIndex(e.getPoint());
        if (index >= 0 && resultList.getCellBounds(index, index).contains(e.getPoint())) {
            resultList.setSelectedIndex(index);
            showMenu(e, results.get(index).path(), false);
        }
    }

    /** The row menu: open (files), and remove from the game through the pack's filter (below a namespace). */
    private void showMenu(MouseEvent e, String path, boolean folder) {
        JPopupMenu menu = new JPopupMenu();
        if (!folder) {
            JMenuItem open = new JMenuItem("Open");
            open.addActionListener(_ -> fire(l -> l.onOpenRequested(path)));
            menu.add(open);
        }
        if ((path.startsWith("data/") || path.startsWith("assets/")) && path.indexOf('/') > 0) {
            if (menu.getComponentCount() > 0) {
                menu.addSeparator();
            }
            JMenuItem remove = new JMenuItem(path.startsWith("data/") ? "Remove from Data Pack…"
                    : "Remove from Resource Pack…");
            remove.setToolTipText("Adds a filter pattern to pack.mcmeta, so the game leaves this out");
            remove.addActionListener(_ -> fire(l -> l.onRemoveRequested(path, folder)));
            menu.add(remove);
        }
        if (menu.getComponentCount() > 0) {
            menu.show(e.getComponent(), e.getX(), e.getY());
        }
    }

    private void activate(Node node) {
        if (node == null || node.loading || node.path == null) {
            return;
        }
        if (!node.folder) {
            fire(l -> l.onOpenRequested(node.path));
            return;
        }
        TreePath row = new TreePath(node.getPath());
        if (tree.isExpanded(row)) {
            tree.collapsePath(row);
        } else {
            tree.expandPath(row);
        }
    }

    private Runnable hideHandler = () -> { };

    /** What the Hide button does: the main window owns the slot this panel sits in. */
    public void setHideHandler(Runnable hide) {
        this.hideHandler = hide;
    }

    private void collapseAll() {
        for (int row = tree.getRowCount() - 1; row >= 0; row--) {
            tree.collapseRow(row);
        }
    }

    private void filterChanged() {
        String text = filter.getText();
        fire(l -> l.onFilterChanged(text));
    }

    private static void bind(JComponent component, KeyStroke key, String name, Runnable action) {
        component.getInputMap(JComponent.WHEN_FOCUSED).put(key, name);
        component.getActionMap().put(name, new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                action.run();
            }
        });
    }

    private void fire(Consumer<Listener> event) {
        if (listener != null) {
            event.accept(listener);
        }
    }

    // --- VanillaView ---

    @Override
    public void setListener(Listener listener) {
        this.listener = listener;
    }

    @Override
    public void showEmpty(String message) {
        version.setText("");
        version.setToolTipText(null);
        emptyMessage.setText("<html><div style='text-align:center'>" + message + "</div></html>");
        filter.setEnabled(false);
        model.setRoot(null);
        nodes.clear();
        cards.show(body, EMPTY_CARD);
    }

    @Override
    public void setVersion(String versionTitle, String tooltip) {
        version.setText(versionTitle);
        version.setToolTipText(tooltip);
        title.setToolTipText(tooltip);
        filter.setEnabled(true);
        nodes.clear();
        Node root = new Node("", versionTitle, true, false);
        root.add(Node.loadingRow());
        nodes.put("", root);
        model.setRoot(root);
        cards.show(body, filter.getText().isBlank() ? TREE_CARD : RESULTS_CARD);
    }

    @Override
    public void setChildren(String folder, List<VanillaFiles.Entry> children) {
        Node parent = nodes.get(folder);
        if (parent == null) {
            return;
        }
        for (int i = 0; i < parent.getChildCount(); i++) {
            Node child = (Node) parent.getChildAt(i);
            if (child.path != null) {
                nodes.remove(child.path);
            }
        }
        parent.removeAllChildren();
        for (VanillaFiles.Entry entry : children) {
            Node node = new Node(entry.path(), entry.name(), entry.folder(), false);
            if (entry.folder()) {
                node.add(Node.loadingRow());
            }
            nodes.put(entry.path(), node);
            parent.add(node);
        }
        model.nodeStructureChanged(parent);
        if (parent == model.getRoot()) {
            silentExpand = true;
            try {
                tree.expandPath(new TreePath(parent));
            } finally {
                silentExpand = false;
            }
        }
    }

    @Override
    public void showTree() {
        if (model.getRoot() != null) {
            cards.show(body, TREE_CARD);
        }
    }

    @Override
    public void showResults(List<VanillaFiles.Entry> entries, String text) {
        results.clear();
        results.addAll(entries);
        summary.setText(text);
        cards.show(body, RESULTS_CARD);
    }

    @Override
    public boolean confirm(String dialogTitle, String message) {
        return JOptionPane.showConfirmDialog(SwingUtilities.getWindowAncestor(this), message, dialogTitle,
                JOptionPane.OK_CANCEL_OPTION, JOptionPane.QUESTION_MESSAGE) == JOptionPane.OK_OPTION;
    }

    /** The folders above {@code path}, outermost first ({@code data}, {@code minecraft} …). */
    private static List<String> ancestors(String path) {
        String[] parts = path.split("/");
        return Arrays.asList(parts).subList(0, Math.max(0, parts.length - 1));
    }

    /** Labels rows like the project tree: kind icons for folders, bold namespaces, file type icons. */
    private static final class Renderer extends DefaultTreeCellRenderer {
        @Override
        public java.awt.Component getTreeCellRendererComponent(JTree tree, Object value, boolean selected, boolean expanded,
                                                      boolean leaf, int row, boolean hasFocus) {
            super.getTreeCellRendererComponent(tree, value, selected, expanded, leaf, row, hasFocus);
            Node node = (Node) value;
            setFont(tree.getFont());
            setToolTipText(node.path);
            if (node.loading) {
                setIcon(null);
                setForeground(UIManager.getColor("Label.disabledForeground"));
            } else if (node.folder) {
                List<String> ancestors = ancestors(node.path);
                setIcon(FolderIcons.forFolder(node.name, ancestors, expanded));
                if (FolderIcons.isNamespace(node.name, ancestors)) {
                    setFont(tree.getFont().deriveFont(Font.BOLD));
                }
            } else {
                setIcon(FileTypeIcons.forName(node.name));
            }
            return this;
        }
    }

    /** A matching file: its name, then its folder dimmed. */
    private static final class ResultRenderer extends DefaultListCellRenderer {
        @Override
        public java.awt.Component getListCellRendererComponent(JList<?> list, Object value, int index, boolean selected,
                                                      boolean focused) {
            super.getListCellRendererComponent(list, value, index, selected, focused);
            VanillaFiles.Entry entry = (VanillaFiles.Entry) value;
            int slash = entry.path().lastIndexOf('/');
            String folder = slash < 0 ? "" : entry.path().substring(0, slash);
            Color dim = UIManager.getColor(selected ? "List.selectionForeground" : "Label.disabledForeground");
            String hex = dim == null ? "#808080" : String.format("#%06x", dim.getRGB() & 0xFFFFFF);
            setText("<html>" + escape(entry.name()) + "&nbsp;&nbsp;<span style='color:" + hex + "'>" + escape(folder)
                    + "</span></html>");
            setIcon(FileTypeIcons.forName(entry.name()));
            setToolTipText(entry.path());
            return this;
        }

        private static String escape(String text) {
            return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
        }
    }
}
