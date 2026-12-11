package com.asdrucorp.intellip.ui.explorer;

import com.asdrucorp.intellip.language.OutlineNode;
import com.asdrucorp.intellip.presenter.OutlineView;
import com.formdev.flatlaf.FlatClientProperties;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Component;

import javax.swing.AbstractAction;
import javax.swing.BorderFactory;
import javax.swing.Icon;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JToolBar;
import javax.swing.JTree;
import javax.swing.KeyStroke;
import javax.swing.SwingConstants;
import javax.swing.ToolTipManager;
import javax.swing.UIManager;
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
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.event.ActionEvent;
import java.awt.event.HierarchyEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * The Structure tool window, stacked below the project tree like Vanilla Files: the active file's members and array
 * items as a tree ({@code pools › [0] › entries}), each with what it holds dimmed after it (an object's type, a value).
 * Passive: a click (or Enter, or a double click) on a row goes to the {@link Listener}; the presenter marks the row at
 * the caret with {@link #selectPath}.
 */
@Component
@Lazy
public final class OutlinePanel extends JPanel implements OutlineView {

    private static final String EMPTY_CARD = "empty";
    private static final String TREE_CARD = "tree";
    private static final String KEY_SEPARATOR = "\u0000";

    private final JLabel title = new JLabel("Structure");
    private final JLabel fileName = new JLabel();
    private final CardLayout cards = new CardLayout();
    private final JPanel body = new JPanel(cards);
    private final JLabel emptyMessage = new JLabel();
    private final DefaultTreeModel model = new DefaultTreeModel(new DefaultMutableTreeNode());
    private final JTree tree = new JTree(model);
    private Listener listener;
    private Runnable hideHandler = () -> { };
    /** The file the tree shows, so a new file starts collapsed and an edited one keeps what was expanded. */
    private String shownTitle;
    private boolean shown;

    public OutlinePanel() {
        super(new BorderLayout());
        add(createHeader(), BorderLayout.NORTH);
        emptyMessage.setHorizontalAlignment(SwingConstants.CENTER);
        emptyMessage.setVerticalAlignment(SwingConstants.TOP);
        emptyMessage.setBorder(BorderFactory.createEmptyBorder(16, 12, 12, 12));
        emptyMessage.setForeground(UIManager.getColor("Label.disabledForeground"));
        body.add(emptyMessage, EMPTY_CARD);
        body.add(createTree(), TREE_CARD);
        add(body, BorderLayout.CENTER);
        setPreferredSize(new Dimension(260, 260));
        cards.show(body, EMPTY_CARD);
        // Kept up to date only while it shows: the presenter learns when that changes.
        addHierarchyListener(e -> {
            if ((e.getChangeFlags() & HierarchyEvent.SHOWING_CHANGED) != 0 && isShowing() != shown) {
                shown = isShowing();
                if (listener != null) {
                    listener.onShownChanged(shown);
                }
            }
        });
    }

    private JComponent createHeader() {
        JPanel header = new JPanel(new BorderLayout(6, 0));
        header.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(1, 0, 0, 0, UIManager.getColor("Component.borderColor")),
                BorderFactory.createEmptyBorder(2, 10, 2, 4)));
        title.setFont(title.getFont().deriveFont(Font.BOLD));
        fileName.setForeground(UIManager.getColor("Label.disabledForeground"));
        JPanel labels = new JPanel(new BorderLayout(8, 0));
        labels.setOpaque(false);
        labels.add(title, BorderLayout.WEST);
        labels.add(fileName, BorderLayout.CENTER);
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
        tree.setRootVisible(false);
        tree.setShowsRootHandles(true);
        tree.setToggleClickCount(0);
        tree.setEditable(false);
        tree.setLargeModel(true);
        tree.getSelectionModel().setSelectionMode(TreeSelectionModel.SINGLE_TREE_SELECTION);
        tree.setCellRenderer(new Renderer());
        ToolTipManager.sharedInstance().registerComponent(tree);
        tree.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                if (e.getButton() != MouseEvent.BUTTON1) {
                    return;
                }
                TreePath path = tree.getPathForLocation(e.getX(), e.getY());
                if (path != null) {
                    choose(path, e.getClickCount() >= 2);
                }
            }
        });
        tree.getInputMap(JComponent.WHEN_FOCUSED).put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0), "intellip.open");
        tree.getActionMap().put("intellip.open", new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                TreePath path = tree.getSelectionPath();
                if (path != null) {
                    choose(path, true);
                }
            }
        });
        JScrollPane scroll = new JScrollPane(tree);
        scroll.setBorder(BorderFactory.createEmptyBorder());
        return scroll;
    }

    private void choose(TreePath path, boolean focusEditor) {
        if (listener != null && ((DefaultMutableTreeNode) path.getLastPathComponent()).getUserObject()
                instanceof OutlineNode row) {
            listener.onRowChosen(row, focusEditor);
        }
    }

    @Override
    public void setListener(Listener listener) {
        this.listener = listener;
        if (shown) {
            listener.onShownChanged(true);
        }
    }

    @Override
    public void showEmpty(String message) {
        emptyMessage.setText(message);
        fileName.setText("");
        shownTitle = null;
        model.setRoot(new DefaultMutableTreeNode());
        cards.show(body, EMPTY_CARD);
    }

    @Override
    public void showOutline(String title, List<OutlineNode> rows) {
        boolean sameFile = title.equals(shownTitle);
        Set<String> expanded = sameFile ? expandedKeys() : Set.of();
        DefaultMutableTreeNode root = new DefaultMutableTreeNode();
        rows.forEach(row -> root.add(node(row)));
        model.setRoot(root);
        if (sameFile) {
            expand(root, "", expanded);
        } else {
            // A file opened afresh shows its top level and one level below it.
            for (int i = 0; i < root.getChildCount(); i++) {
                tree.expandPath(new TreePath(((DefaultMutableTreeNode) root.getChildAt(i)).getPath()));
            }
        }
        shownTitle = title;
        fileName.setText(title);
        fileName.setToolTipText(title);
        cards.show(body, TREE_CARD);
    }

    private static DefaultMutableTreeNode node(OutlineNode row) {
        DefaultMutableTreeNode node = new DefaultMutableTreeNode(row, !row.children().isEmpty());
        row.children().forEach(child -> node.add(node(child)));
        return node;
    }

    /** Every expanded row, named by the labels from the top down. */
    private Set<String> expandedKeys() {
        Set<String> keys = new HashSet<>();
        DefaultMutableTreeNode root = (DefaultMutableTreeNode) model.getRoot();
        Enumeration<TreePath> open = tree.getExpandedDescendants(new TreePath(root));
        for (TreePath path : open == null ? Collections.<TreePath>emptyList() : Collections.list(open)) {
            keys.add(keyOf(path));
        }
        return keys;
    }

    private void expand(DefaultMutableTreeNode parent, String parentKey, Set<String> keys) {
        for (int i = 0; i < parent.getChildCount(); i++) {
            DefaultMutableTreeNode child = (DefaultMutableTreeNode) parent.getChildAt(i);
            String key = parentKey + KEY_SEPARATOR + ((OutlineNode) child.getUserObject()).label();
            if (keys.contains(key)) {
                tree.expandPath(new TreePath(child.getPath()));
                expand(child, key, keys);
            }
        }
    }

    private static String keyOf(TreePath path) {
        StringBuilder key = new StringBuilder();
        for (Object part : path.getPath()) {
            if (((DefaultMutableTreeNode) part).getUserObject() instanceof OutlineNode row) {
                key.append(KEY_SEPARATOR).append(row.label());
            }
        }
        return key.toString();
    }

    @Override
    public void selectPath(List<OutlineNode> path) {
        DefaultMutableTreeNode node = (DefaultMutableTreeNode) model.getRoot();
        List<Object> nodes = new ArrayList<>();
        nodes.add(node);
        for (OutlineNode step : path) {
            DefaultMutableTreeNode next = null;
            for (int i = 0; i < node.getChildCount() && next == null; i++) {
                DefaultMutableTreeNode child = (DefaultMutableTreeNode) node.getChildAt(i);
                if (child.getUserObject() instanceof OutlineNode row && row.start() == step.start()) {
                    next = child;
                }
            }
            if (next == null) {
                break;
            }
            nodes.add(next);
            node = next;
        }
        if (nodes.size() == 1) {
            tree.clearSelection();
            return;
        }
        TreePath treePath = new TreePath(nodes.toArray());
        tree.setSelectionPath(treePath);
        tree.scrollPathToVisible(treePath);
    }

    /** What the Hide button does: the main window owns the slot this panel sits in. */
    public void setHideHandler(Runnable hide) {
        this.hideHandler = hide;
    }

    private void collapseAll() {
        for (int row = tree.getRowCount() - 1; row >= 0; row--) {
            tree.collapseRow(row);
        }
    }

    /** A row: its label, then what it holds dimmed. */
    private static final class Renderer extends DefaultTreeCellRenderer {
        @Override
        public java.awt.Component getTreeCellRendererComponent(JTree tree, Object value, boolean selected,
                                                               boolean expanded, boolean leaf, int row, boolean focus) {
            super.getTreeCellRendererComponent(tree, value, selected, expanded, leaf, row, focus);
            if (!(((DefaultMutableTreeNode) value).getUserObject() instanceof OutlineNode node)) {
                return this;
            }
            String text = "<html>" + escape(node.label());
            if (node.detail() != null) {
                Color dim = UIManager.getColor(selected ? "Tree.selectionForeground" : "Label.disabledForeground");
                String hex = dim == null ? "#808080" : String.format("#%06x", dim.getRGB() & 0xFFFFFF);
                text += "&nbsp;&nbsp;<span style='color:" + hex + "'>" + escape(node.detail()) + "</span>";
            }
            setText(text + "</html>");
            setIcon(KindIcon.of(node.kind()));
            setToolTipText(node.detail() == null ? node.label() : node.label() + "  " + node.detail());
            return this;
        }

        private static String escape(String text) {
            return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace(" ", "&nbsp;");
        }
    }

    /** {@code {}} for objects, {@code []} for arrays, a dot for values, in the editor's colors for them. */
    private record KindIcon(String glyph, Color color) implements Icon {
        private static final KindIcon OBJECT = new KindIcon("{}", new Color(0xCC7832));
        private static final KindIcon ARRAY = new KindIcon("[]", new Color(0x6897BB));
        private static final KindIcon VALUE = new KindIcon("•", new Color(0x6A8759));

        static Icon of(OutlineNode.Kind kind) {
            return switch (kind) {
                case OBJECT -> OBJECT;
                case ARRAY -> ARRAY;
                case VALUE -> VALUE;
            };
        }

        @Override
        public void paintIcon(java.awt.Component c, Graphics g, int x, int y) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            g2.setFont(c.getFont().deriveFont(Font.BOLD, 11f));
            g2.setColor(color);
            var metrics = g2.getFontMetrics();
            int width = metrics.stringWidth(glyph);
            g2.drawString(glyph, x + (getIconWidth() - width) / 2,
                    y + (getIconHeight() + metrics.getAscent() - metrics.getDescent()) / 2);
            g2.dispose();
        }

        @Override
        public int getIconWidth() {
            return 16;
        }

        @Override
        public int getIconHeight() {
            return 16;
        }
    }
}
