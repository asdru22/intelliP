package com.asdrucorp.intellip.ui.explorer;

import com.asdrucorp.intellip.git.GitChange;
import com.asdrucorp.intellip.presenter.ProjectTreeView;
import com.asdrucorp.intellip.project.FileEntry;
import com.asdrucorp.intellip.settings.KeyAction;
import com.asdrucorp.intellip.ui.KeyBindings;
import com.asdrucorp.intellip.ui.git.GitIcons;
import com.formdev.flatlaf.FlatClientProperties;
import com.formdev.flatlaf.FlatLaf;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Component;

import javax.swing.AbstractAction;
import javax.swing.AbstractButton;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.ButtonGroup;
import javax.swing.DropMode;
import javax.swing.Icon;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JMenuItem;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JScrollPane;
import javax.swing.JToggleButton;
import javax.swing.JToolBar;
import javax.swing.JTree;
import javax.swing.KeyStroke;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import javax.swing.ToolTipManager;
import javax.swing.TransferHandler;
import javax.swing.UIManager;
import javax.swing.event.TreeExpansionEvent;
import javax.swing.event.TreeWillExpandListener;
import javax.swing.tree.DefaultMutableTreeNode;
import javax.swing.tree.DefaultTreeCellRenderer;
import javax.swing.tree.DefaultTreeModel;
import javax.swing.tree.TreeNode;
import javax.swing.tree.TreePath;
import javax.swing.tree.TreeSelectionModel;
import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.GridLayout;
import java.awt.Rectangle;
import java.awt.Toolkit;
import java.awt.datatransfer.DataFlavor;
import java.awt.datatransfer.StringSelection;
import java.awt.datatransfer.Transferable;
import java.awt.event.ActionEvent;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.io.File;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * The project tree sidebar, like VS Code's explorer. Passive: it shows the folders the presenter pushes, and reports
 * clicks, keys, drags and drops. File operations, validation and watching the disk are the presenter's.
 *
 * <p>The title is the project folder's name, and the folder itself is not a row, so the top level is its children.
 * Each {@link Section} has its own tree (keeping its expansion while hidden); with more than one, tabs above the
 * tree switch between them.
 */
@Component
@Lazy
public final class ProjectTreePanel extends JPanel implements ProjectTreeView {

    private static final String EMPTY_CARD = "empty";
    private static final String TREE_CARD = "tree";

    private enum Kind { ROOT, ENTRY, PLACEHOLDER, LOADING }

    /**
     * A row of the tree. {@code toString} is the label.
     *
     * <p>Like VS Code's compact folders, a folder whose only child is a folder shares its row with it: the row stands
     * for a {@linkplain #chain chain} of folders and reads {@code a/b/c}. Its children are those of the last folder.
     * Clicking a segment {@linkplain #focus focuses} it, so the context menu and keys act on that folder.
     */
    private static final class FileNode extends DefaultMutableTreeNode {
        /** The folders this row stands for, outermost first; one for a plain row, empty for loading/placeholder rows. */
        final List<Path> chain = new ArrayList<>();
        /** The file, or the last folder of the chain (the one whose children are shown). */
        Path path;
        /** The name of the first entry of the chain: the one its parent folder lists. */
        final String name;
        final boolean directory;
        final Kind kind;
        /** The segment of a compact row last clicked; -1 means the last one. */
        int focus = -1;

        FileNode(Path path, String name, boolean directory, Kind kind) {
            super(null, directory);
            this.path = path;
            this.name = name;
            this.directory = directory;
            this.kind = kind;
            if (path != null) {
                chain.add(path);
            }
        }

        static FileNode loading() {
            return new FileNode(null, "Loading…", false, Kind.LOADING);
        }

        static String segmentName(Path path) {
            Path name = path.getFileName();
            return name == null ? path.toString() : name.toString();
        }

        boolean hasLoadingChild() {
            return getChildCount() > 0 && ((FileNode) getChildAt(0)).kind == Kind.LOADING;
        }

        boolean hasPlaceholderChild() {
            return getChildCount() > 0 && ((FileNode) getChildAt(0)).kind == Kind.PLACEHOLDER;
        }

        boolean compact() {
            return chain.size() > 1;
        }

        Path first() {
            return chain.isEmpty() ? null : chain.getFirst();
        }

        /** The folder menu actions and keys act on: the focused segment of a compact row, else {@link #path}. */
        Path focused() {
            return focus >= 0 && focus < chain.size() ? chain.get(focus) : path;
        }

        @Override
        public String toString() {
            if (!compact()) {
                return name;
            }
            StringBuilder label = new StringBuilder();
            for (Path folder : chain) {
                label.append(label.isEmpty() ? "" : "/").append(segmentName(folder));
            }
            return label.toString();
        }
    }

    private final CardLayout cards = new CardLayout();
    private final JPanel body = new JPanel(cards);
    private final JLabel title = new JLabel("Project");
    private final JToggleButton packTabsButton = new JToggleButton(ExplorerIcons.packTabs());
    private final JPanel tabBar = new JPanel(new GridLayout(1, 0));
    private final CardLayout sectionCards = new CardLayout();
    private final JPanel sectionPanel = new JPanel(sectionCards);
    private final Map<Path, FileTree> trees = new LinkedHashMap<>();
    private final Map<Path, JToggleButton> tabs = new LinkedHashMap<>();
    private final String revealLabel;

    private ButtonGroup tabGroup = new ButtonGroup();
    private FileTree active;
    private Listener listener;
    private boolean silentExpand;
    private int treeIndent = 18;
    /** What the active version reads below {@code data/<namespace>/}; null until the presenter says. */
    private volatile Set<String> dataFolders;
    /** Files with uncommitted changes and the folders holding them; their names are colored. */
    private volatile Map<Path, GitChange.Kind> fileStatuses = Map.of();
    /** Paths being dragged from a tree, so a drop knows it is a move and not an external copy. */
    private List<Path> dragging;

    public ProjectTreePanel() {
        super(new BorderLayout());
        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        revealLabel = os.contains("win") ? "Reveal in File Explorer" : os.contains("mac") ? "Reveal in Finder" : "Open Containing Folder";

        add(createHeader(), BorderLayout.NORTH);
        body.add(createEmptyState(), EMPTY_CARD);
        JPanel treeCard = new JPanel(new BorderLayout());
        tabBar.setBorder(BorderFactory.createMatteBorder(0, 0, 1, 0, UIManager.getColor("Component.borderColor")));
        tabBar.setVisible(false);
        treeCard.add(tabBar, BorderLayout.NORTH);
        treeCard.add(sectionPanel, BorderLayout.CENTER);
        body.add(treeCard, TREE_CARD);
        add(body, BorderLayout.CENTER);
        setPreferredSize(new Dimension(260, 400));
        cards.show(body, EMPTY_CARD);
    }

    private JComponent createHeader() {
        JPanel header = new JPanel(new BorderLayout(6, 0));
        header.setBorder(BorderFactory.createEmptyBorder(2, 10, 2, 4));
        title.setFont(title.getFont().deriveFont(Font.BOLD));
        header.add(title, BorderLayout.CENTER);

        JToolBar toolbar = new JToolBar();
        toolbar.setFloatable(false);
        toolbar.setOpaque(false);
        toolbar.setBorder(BorderFactory.createEmptyBorder());
        toolbar.add(toolButton(new JButton(ExplorerIcons.newFile()), "New File…",
                () -> fire(l -> l.onNewFileRequested(selectedTarget()))));
        toolbar.add(toolButton(new JButton(ExplorerIcons.newFolder()), "New Folder…",
                () -> fire(l -> l.onNewFolderRequested(selectedTarget()))));
        toolbar.add(toolButton(new JButton(ExplorerIcons.refresh()), "Refresh from Disk", () -> fire(Listener::onRefreshRequested)));
        toolbar.add(toolButton(new JButton(ExplorerIcons.collapseAll()), "Collapse All", () -> {
            if (active != null) {
                active.collapseAll();
            }
        }));
        toolbar.add(toolButton(packTabsButton, "Show Packs as Tabs",
                () -> fire(l -> l.onPackTabsToggled(packTabsButton.isSelected()))));
        packTabsButton.setVisible(false);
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

    private JComponent createEmptyState() {
        JPanel panel = new JPanel();
        panel.setLayout(new BoxLayout(panel, BoxLayout.Y_AXIS));
        panel.setBorder(BorderFactory.createEmptyBorder(24, 16, 16, 16));
        JLabel text = new JLabel("<html><div style='text-align:center'>You have not yet opened a folder.</div></html>");
        text.setHorizontalAlignment(SwingConstants.CENTER);
        text.setForeground(UIManager.getColor("Label.disabledForeground"));
        text.setAlignmentX(CENTER_ALIGNMENT);
        JButton open = new JButton("Open Folder…");
        open.setAlignmentX(CENTER_ALIGNMENT);
        open.addActionListener(_ -> fire(Listener::onOpenFolderRequested));
        panel.add(text);
        panel.add(Box.createVerticalStrut(12));
        panel.add(open);
        panel.add(Box.createVerticalGlue());
        return panel;
    }

    // --- ProjectTreeView ---

    @Override
    public void setListener(Listener listener) {
        this.listener = listener;
    }

    @Override
    public void showEmpty() {
        clearSections();
        title.setText("Project");
        title.setToolTipText(null);
        packTabsButton.setVisible(false);
        cards.show(body, EMPTY_CARD);
    }

    @Override
    public void setRoot(Path root, String name) {
        clearSections();
        title.setText(name);
        title.setToolTipText(root.toString());
        cards.show(body, TREE_CARD);
    }

    @Override
    public void setSections(List<Section> sections) {
        Map<Path, FileTree> kept = new HashMap<>();
        for (Section section : sections) {
            FileTree tree = trees.get(section.root());
            kept.put(section.root(), tree != null ? tree : new FileTree(section.root(), section.label()));
        }
        for (Map.Entry<Path, FileTree> old : trees.entrySet()) {
            if (kept.get(old.getKey()) != old.getValue()) {
                old.getValue().dispose();
            }
        }
        trees.clear();
        tabs.clear();
        sectionPanel.removeAll();
        tabBar.removeAll();
        tabGroup = new ButtonGroup();
        for (Section section : sections) {
            FileTree tree = kept.get(section.root());
            trees.put(section.root(), tree);
            sectionPanel.add(tree.scroll, cardName(section.root()));
            JToggleButton tab = new JToggleButton(section.label());
            tab.setToolTipText(section.description() + " · " + section.root());
            tab.setFocusable(false);
            tab.putClientProperty(FlatClientProperties.BUTTON_TYPE, FlatClientProperties.BUTTON_TYPE_TAB);
            tab.addActionListener(_ -> fire(l -> l.onSectionSelected(section.root())));
            tabGroup.add(tab);
            tabs.put(section.root(), tab);
            tabBar.add(tab);
        }
        if (active != null && !trees.containsValue(active)) {
            active = null;
        }
        tabBar.setVisible(sections.size() > 1);
        sectionPanel.revalidate();
        sectionPanel.repaint();
        tabBar.revalidate();
    }

    @Override
    public void showSection(Path root) {
        FileTree tree = trees.get(root);
        if (tree == null) {
            return;
        }
        if (active != null && active != tree) {
            active.nameEditor.cancel();
        }
        active = tree;
        sectionCards.show(sectionPanel, cardName(root));
        tabs.get(root).setSelected(true);
    }

    @Override
    public void setPackTabs(boolean enabled, boolean available) {
        packTabsButton.setSelected(enabled);
        packTabsButton.setVisible(available);
    }

    @Override
    public void setChildren(Path directory, List<FileEntry> children) {
        for (FileTree tree : trees.values()) {
            tree.setChildren(directory, children);
        }
    }

    @Override
    public void startCreate(Path parent, boolean folder) {
        FileTree tree = treeShowing(parent);
        if (tree != null) {
            tree.startCreate(parent, folder);
        }
    }

    @Override
    public void startRename(Path path) {
        FileTree tree = treeShowing(path);
        if (tree != null) {
            tree.startRename(path);
        }
    }

    @Override
    public void setDataFolders(Set<String> folders) {
        this.dataFolders = folders;
        trees.values().forEach(tree -> tree.tree.repaint());
    }

    @Override
    public void setFileStatuses(Map<Path, GitChange.Kind> statuses) {
        this.fileStatuses = Map.copyOf(statuses);
        trees.values().forEach(tree -> tree.tree.repaint());
    }

    @Override
    public void setTreeIndent(int treeIndent) {
        this.treeIndent = treeIndent;
        trees.values().forEach(tree -> tree.tree.setIndent(treeIndent));
    }

    @Override
    public void reveal(Path path) {
        FileTree tree = treeShowing(path);
        if (tree != null) {
            tree.reveal(path);
        }
    }

    @Override
    public boolean confirm(String title, String message, String confirmLabel) {
        Object[] options = {confirmLabel, "Cancel"};
        return JOptionPane.showOptionDialog(SwingUtilities.getWindowAncestor(this), message, title,
                JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE, null, options, options[0]) == 0;
    }

    @Override
    public void showError(String message) {
        JOptionPane.showMessageDialog(SwingUtilities.getWindowAncestor(this), message, "intelliP", JOptionPane.ERROR_MESSAGE);
    }

    @Override
    public void copyToClipboard(String text) {
        Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(text), null);
    }

    // --- helpers ---

    private void fire(Consumer<Listener> event) {
        if (listener != null) {
            event.accept(listener);
        }
    }

    /** The visible tree if it has a row (or the hidden root) for {@code path}. */
    private FileTree treeShowing(Path path) {
        return active != null && active.nodes.containsKey(path) ? active : null;
    }

    private Path selectedTarget() {
        return active == null ? null : active.selectedTarget();
    }

    private void clearSections() {
        trees.values().forEach(FileTree::dispose);
        trees.clear();
        tabs.clear();
        tabGroup = new ButtonGroup();
        sectionPanel.removeAll();
        tabBar.removeAll();
        tabBar.setVisible(false);
        active = null;
    }

    private static String cardName(Path root) {
        return root.toString();
    }

    private static JMenuItem item(String text, KeyStroke accelerator, Runnable action) {
        JMenuItem item = new JMenuItem(text);
        item.setAccelerator(accelerator);
        item.addActionListener(_ -> action.run());
        return item;
    }

    /** One section's tree: its folder is the hidden root, its children the top level. */
    private final class FileTree {
        final DefaultTreeModel model = new DefaultTreeModel(null, true);
        final HandlelessTree tree = new HandlelessTree(model);
        final JScrollPane scroll = new JScrollPane(tree);
        final InlineNameEditor nameEditor = new InlineNameEditor(tree);
        final Map<Path, FileNode> nodes = new HashMap<>();

        FileTree(Path root, String name) {
            tree.setIndent(treeIndent);
            scroll.setBorder(BorderFactory.createEmptyBorder());
            tree.setRootVisible(false);
            // No expand arrows: a click anywhere on a folder's row opens or closes it (see mouseClicked).
            tree.setShowsRootHandles(false);
            tree.setToggleClickCount(0);
            tree.setEditable(false);
            tree.getSelectionModel().setSelectionMode(TreeSelectionModel.DISCONTIGUOUS_TREE_SELECTION);
            tree.setCellRenderer(new Renderer(() -> dataFolders, () -> fileStatuses));
            tree.setDragEnabled(true);
            tree.setDropMode(DropMode.ON);
            tree.setTransferHandler(new FilesTransferHandler(this));
            ToolTipManager.sharedInstance().registerComponent(tree);

            tree.addTreeWillExpandListener(new TreeWillExpandListener() {
                @Override
                public void treeWillExpand(TreeExpansionEvent event) {
                    FileNode node = (FileNode) event.getPath().getLastPathComponent();
                    if (!silentExpand && node.hasLoadingChild()) {
                        fire(l -> l.onExpanded(node.path));
                    }
                }

                @Override
                public void treeWillCollapse(TreeExpansionEvent event) {
                }
            });

            bind(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0), "intellip.open", this::openSelection);
            KeyBindings.bind(tree, JComponent.WHEN_FOCUSED, KeyAction.TREE_RENAME, this::renameSelection);
            KeyBindings.bind(tree, JComponent.WHEN_FOCUSED, KeyAction.TREE_DELETE, this::deleteSelection);
            KeyBindings.bind(tree, JComponent.WHEN_FOCUSED, KeyAction.TREE_UNDO, () -> fire(Listener::onUndoRequested));
            KeyBindings.bind(tree, JComponent.WHEN_FOCUSED, KeyAction.TREE_REDO, () -> fire(Listener::onRedoRequested));
            KeyBindings.bind(tree, JComponent.WHEN_FOCUSED, KeyAction.COPY_PATH,
                    () -> fire(l -> l.onCopyPathRequested(selectedPaths(), false)));
            KeyBindings.bind(tree, JComponent.WHEN_FOCUSED, KeyAction.COPY_RELATIVE_PATH,
                    () -> fire(l -> l.onCopyPathRequested(selectedPaths(), true)));

            tree.addMouseListener(new MouseAdapter() {
                @Override
                public void mousePressed(MouseEvent e) {
                    maybeShowMenu(e);
                }

                @Override
                public void mouseReleased(MouseEvent e) {
                    maybeShowMenu(e);
                }

                @Override
                public void mouseClicked(MouseEvent e) {
                    if (!SwingUtilities.isLeftMouseButton(e)
                            || (e.getModifiersEx() & (InputEvent.CTRL_DOWN_MASK | InputEvent.SHIFT_DOWN_MASK)) != 0) {
                        return;
                    }
                    FileNode node = nodeAt(e.getY());
                    if (node == null || node.kind != Kind.ENTRY) {
                        return;
                    }
                    if (!node.directory) {
                        if (e.getClickCount() == 1) {
                            fire(l -> l.onOpenRequested(node.path));
                        }
                        return;
                    }
                    // Every click toggles a folder, even quick ones the system counts as double clicks.
                    focusSegment(node, e.getX());
                    TreePath row = new TreePath(node.getPath());
                    if (tree.isExpanded(row)) {
                        tree.collapsePath(row);
                    } else {
                        tree.expandPath(row);
                    }
                }
            });

            FileNode rootNode = new FileNode(root, name, true, Kind.ROOT);
            rootNode.add(FileNode.loading());
            nodes.put(root, rootNode);
            model.setRoot(rootNode);
            expandSilently(new TreePath(rootNode));
        }

        void dispose() {
            nameEditor.cancel();
        }

        private void bind(KeyStroke key, String name, Runnable action) {
            tree.getInputMap(JComponent.WHEN_FOCUSED).put(key, name);
            tree.getActionMap().put(name, new AbstractAction() {
                @Override
                public void actionPerformed(ActionEvent e) {
                    action.run();
                }
            });
        }

        void setChildren(Path directory, List<FileEntry> children) {
            FileNode parent = nodes.get(directory);
            if (parent == null || !parent.directory) {
                return;
            }
            FileEntry onlyFolder = children.size() == 1 && children.getFirst().directory() ? children.getFirst() : null;
            if (!directory.equals(parent.path)) {
                // A folder in the middle of a compact row: unless it still holds just the next one, the row splits there.
                int index = parent.chain.indexOf(directory);
                if (index < 0 || onlyFolder != null && onlyFolder.path().equals(parent.chain.get(index + 1))) {
                    return;
                }
                split(parent, index);
            }
            if (onlyFolder != null && parent.kind == Kind.ENTRY && !parent.hasPlaceholderChild()) {
                absorb(parent, onlyFolder);
                return;
            }
            TreePath parentPath = new TreePath(parent.getPath());
            boolean expanded = tree.isExpanded(parentPath) || parent.kind == Kind.ROOT;

            Map<Path, FileEntry> wanted = new HashMap<>();
            for (FileEntry entry : children) {
                wanted.put(entry.path(), entry);
            }
            for (int i = parent.getChildCount() - 1; i >= 0; i--) {
                FileNode child = (FileNode) parent.getChildAt(i);
                if (child.kind == Kind.LOADING) {
                    model.removeNodeFromParent(child);
                } else if (child.kind == Kind.ENTRY) {
                    FileEntry entry = wanted.get(child.first());
                    if (entry == null || entry.directory() != child.directory || !entry.name().equals(child.name)) {
                        forget(child);
                        model.removeNodeFromParent(child);
                    }
                }
            }
            int offset = parent.getChildCount() > 0 && ((FileNode) parent.getChildAt(0)).kind == Kind.PLACEHOLDER ? 1 : 0;
            for (int i = 0; i < children.size(); i++) {
                FileEntry entry = children.get(i);
                int index = i + offset;
                FileNode existing = nodes.get(entry.path());
                if (existing != null && existing.getParent() == parent) {
                    if (parent.getIndex(existing) != index) {
                        model.removeNodeFromParent(existing);
                        model.insertNodeInto(existing, parent, index);
                    }
                    continue;
                }
                FileNode node = new FileNode(entry.path(), entry.name(), entry.directory(), Kind.ENTRY);
                if (entry.directory()) {
                    node.add(FileNode.loading());
                }
                nodes.put(entry.path(), node);
                model.insertNodeInto(node, parent, index);
            }
            if (expanded && !tree.isExpanded(parentPath)) {
                expandSilently(parentPath);
            }
        }

        /**
         * {@code only} is the single entry of {@code node}'s last folder and a folder: it joins the row
         * ({@code a} becomes {@code a/b}), bringing its children along if it had a row of its own.
         */
        private void absorb(FileNode node, FileEntry only) {
            TreePath row = new TreePath(node.getPath());
            boolean expanded = tree.isExpanded(row);
            FileNode child = nodes.get(only.path());
            if (child != null && (child.getParent() != node || !child.directory)) {
                child = null;
            }
            List<FileNode> keepExpanded = child == null ? List.of() : expandedBelow(child);
            for (int i = node.getChildCount() - 1; i >= 0; i--) {
                FileNode old = (FileNode) node.getChildAt(i);
                model.removeNodeFromParent(old);
                if (old != child) {
                    forget(old);
                }
            }
            List<Path> added = child != null ? List.copyOf(child.chain) : List.of(only.path());
            node.chain.addAll(added);
            node.path = node.chain.getLast();
            node.focus = -1;
            added.forEach(folder -> nodes.put(folder, node));
            if (child != null) {
                while (child.getChildCount() > 0) {
                    FileNode grandchild = (FileNode) child.getChildAt(0);
                    child.remove(0);
                    model.insertNodeInto(grandchild, node, node.getChildCount());
                }
            } else {
                model.insertNodeInto(FileNode.loading(), node, 0);
            }
            model.nodeChanged(node);
            if (expanded) {
                expandSilently(row);
                keepExpanded.forEach(below -> expandSilently(new TreePath(below.getPath())));
                if (node.hasLoadingChild()) {
                    fire(l -> l.onExpanded(node.path));
                }
            }
        }

        /** Ends the compact row {@code node} after its folder at {@code index}; the folders after it become its child row. */
        private void split(FileNode node, int index) {
            TreePath row = new TreePath(node.getPath());
            boolean expanded = tree.isExpanded(row);
            List<FileNode> keepExpanded = expandedBelow(node);
            List<Path> rest = List.copyOf(node.chain.subList(index + 1, node.chain.size()));
            FileNode tail = new FileNode(rest.getFirst(), FileNode.segmentName(rest.getFirst()), true, Kind.ENTRY);
            tail.chain.clear();
            tail.chain.addAll(rest);
            tail.path = rest.getLast();
            while (node.getChildCount() > 0) {
                FileNode child = (FileNode) node.getChildAt(0);
                model.removeNodeFromParent(child);
                tail.add(child);
            }
            node.chain.subList(index + 1, node.chain.size()).clear();
            node.path = node.chain.getLast();
            node.focus = -1;
            rest.forEach(folder -> nodes.put(folder, tail));
            model.insertNodeInto(tail, node, 0);
            model.nodeChanged(node);
            if (expanded) {
                expandSilently(row);
                expandSilently(new TreePath(tail.getPath()));
            }
            keepExpanded.forEach(below -> expandSilently(new TreePath(below.getPath())));
        }

        /** The expanded rows below {@code node}, not counting itself. */
        private List<FileNode> expandedBelow(FileNode node) {
            List<FileNode> expanded = new ArrayList<>();
            Enumeration<TreePath> paths = tree.getExpandedDescendants(new TreePath(node.getPath()));
            while (paths != null && paths.hasMoreElements()) {
                FileNode below = (FileNode) paths.nextElement().getLastPathComponent();
                if (below != node) {
                    expanded.add(below);
                }
            }
            expanded.sort(Comparator.comparingInt(FileNode::getLevel));
            return expanded;
        }

        /**
         * Which segment of a compact row lies under {@code x}: its index, or -1 (the last folder) outside the text or
         * for a plain row. Measured like the renderer draws it.
         */
        private int segmentAt(FileNode node, int x) {
            if (!node.compact()) {
                return -1;
            }
            TreePath path = new TreePath(node.getPath());
            int row = tree.getRowForPath(path);
            Rectangle bounds = tree.getPathBounds(path);
            if (row < 0 || bounds == null) {
                return -1;
            }
            java.awt.Component rendered = tree.getCellRenderer().getTreeCellRendererComponent(tree, node, false,
                    tree.isExpanded(row), false, row, false);
            if (!(rendered instanceof JLabel label)) {
                return -1;
            }
            Icon icon = label.getIcon();
            int start = bounds.x + label.getInsets().left + (icon == null ? 0 : icon.getIconWidth() + label.getIconTextGap());
            Font font = tree.getFont();
            int slash = tree.getFontMetrics(font).stringWidth("/");
            List<String> names = new ArrayList<>(Renderer.ancestorNames(node));
            int end = start;
            if (x < start) {
                return -1;
            }
            for (int i = 0; i < node.chain.size(); i++) {
                String segment = FileNode.segmentName(node.chain.get(i));
                end += tree.getFontMetrics(font.deriveFont(Renderer.segmentStyle(segment, names, dataFolders)))
                        .stringWidth(segment);
                if (x < end + slash / 2) {
                    return i;
                }
                end += slash;
                names.add(segment);
            }
            return -1;
        }

        /** Focuses the segment of {@code node}'s row under {@code x}. */
        private void focusSegment(FileNode node, int x) {
            if (node.compact()) {
                node.focus = segmentAt(node, x);
                model.nodeChanged(node);
            }
        }

        void startCreate(Path parent, boolean folder) {
            FileNode parentNode = nodes.get(parent);
            if (parentNode == null) {
                return;
            }
            if (!parent.equals(parentNode.path)) {
                // A new entry in the middle of a compact row: the row ends at that folder.
                split(parentNode, parentNode.chain.indexOf(parent));
            }
            nameEditor.cancel();
            expandSilently(new TreePath(parentNode.getPath()));
            FileNode placeholder = new FileNode(null, "", folder, Kind.PLACEHOLDER);
            model.insertNodeInto(placeholder, parentNode, 0);
            TreePath row = new TreePath(placeholder.getPath());
            tree.setSelectionPath(row);
            scrollToRow(row);
            Runnable remove = () -> {
                if (placeholder.getParent() != null) {
                    model.removeNodeFromParent(placeholder);
                }
            };
            nameEditor.begin(row, "", 0,
                    name -> listener.validateNewName(parent, name, folder),
                    name -> folder ? "" : listener.newFileExtension(parent, name),
                    name -> {
                        remove.run();
                        listener.onCreateCommitted(parent, name, folder);
                    },
                    remove);
        }

        void startRename(Path path) {
            FileNode node = nodes.get(path);
            if (node == null || node.kind != Kind.ENTRY) {
                return;
            }
            if (node.compact()) {
                node.focus = node.chain.indexOf(path);
                model.nodeChanged(node);
            }
            TreePath row = new TreePath(node.getPath());
            tree.setSelectionPath(row);
            scrollToRow(row);
            String current = FileNode.segmentName(path);
            int dot = node.directory ? -1 : current.lastIndexOf('.');
            nameEditor.begin(row, current, dot > 0 ? dot : current.length(),
                    name -> listener.validateRename(path, name),
                    name -> "",
                    name -> {
                        if (!name.equals(current)) {
                            listener.onRenameCommitted(path, name);
                        }
                    },
                    () -> { });
        }

        void reveal(Path path) {
            FileNode node = nodes.get(path);
            if (node == null || node.kind != Kind.ENTRY || nameEditor.isActive()) {
                return;
            }
            if (node.compact()) {
                node.focus = path.equals(node.path) ? -1 : node.chain.indexOf(path);
                model.nodeChanged(node);
            }
            TreePath row = new TreePath(node.getPath());
            if (row.getParentPath() != null) {
                tree.expandPath(row.getParentPath());
            }
            tree.setSelectionPath(row);
            scrollToRow(row);
        }

        void collapseAll() {
            for (int row = tree.getRowCount() - 1; row >= 0; row--) {
                tree.collapseRow(row);
            }
        }

        private void openSelection() {
            TreePath lead = tree.getLeadSelectionPath();
            if (lead == null) {
                return;
            }
            FileNode node = (FileNode) lead.getLastPathComponent();
            if (node.kind == Kind.ENTRY && !node.directory) {
                fire(l -> l.onOpenRequested(node.path));
            } else if (tree.isExpanded(lead)) {
                tree.collapsePath(lead);
            } else {
                tree.expandPath(lead);
            }
        }

        private void renameSelection() {
            TreePath lead = tree.getLeadSelectionPath();
            if (lead != null && ((FileNode) lead.getLastPathComponent()).kind == Kind.ENTRY) {
                fire(l -> l.onRenameRequested(((FileNode) lead.getLastPathComponent()).focused()));
            }
        }

        private void deleteSelection() {
            List<Path> selected = selectedPaths();
            if (!selected.isEmpty()) {
                fire(l -> l.onDeleteRequested(selected));
            }
        }

        private void maybeShowMenu(MouseEvent e) {
            if (!e.isPopupTrigger()) {
                return;
            }
            FileNode node = nodeAt(e.getY());
            if (node == null) {
                tree.clearSelection();
            } else {
                TreePath row = new TreePath(node.getPath());
                if (!tree.isPathSelected(row)) {
                    tree.setSelectionPath(row);
                }
                focusSegment(node, e.getX());
            }
            createMenu(node).show(tree, e.getX(), e.getY());
        }

        private JPopupMenu createMenu(FileNode clicked) {
            JPopupMenu menu = new JPopupMenu();
            List<Path> selected = selectedPaths();
            boolean entry = clicked != null && clicked.kind == Kind.ENTRY;
            Path target = entry ? clicked.focused() : null;

            menu.add(item("New File…", null, () -> fire(l -> l.onNewFileRequested(target))));
            menu.add(item("New Folder…", null, () -> fire(l -> l.onNewFolderRequested(target))));
            menu.addSeparator();
            if (entry && selected.size() <= 1) {
                menu.add(item("Rename…", KeyBindings.stroke(KeyAction.TREE_RENAME), () -> fire(l -> l.onRenameRequested(target))));
            }
            if (entry) {
                menu.add(item("Delete", KeyBindings.stroke(KeyAction.TREE_DELETE), this::deleteSelection));
                menu.addSeparator();
            }
            menu.add(item("Copy Path", KeyBindings.stroke(KeyAction.COPY_PATH),
                    () -> fire(l -> l.onCopyPathRequested(selected, false))));
            menu.add(item("Copy Relative Path", KeyBindings.stroke(KeyAction.COPY_RELATIVE_PATH),
                    () -> fire(l -> l.onCopyPathRequested(selected, true))));
            menu.addSeparator();
            menu.add(item(revealLabel, null, () -> fire(l -> l.onRevealRequested(target))));
            menu.add(item("Refresh from Disk", null, () -> fire(Listener::onRefreshRequested)));
            return menu;
        }

        /** Selected files and folders. */
        List<Path> selectedPaths() {
            List<Path> paths = new ArrayList<>();
            TreePath[] selection = tree.getSelectionPaths();
            if (selection != null) {
                for (TreePath row : selection) {
                    FileNode node = (FileNode) row.getLastPathComponent();
                    if (node.kind == Kind.ENTRY) {
                        paths.add(node.focused());
                    }
                }
            }
            return paths;
        }

        /** The selected file or folder that "New File" should go next to, or {@code null} for the section's top level. */
        Path selectedTarget() {
            TreePath lead = tree.getLeadSelectionPath();
            if (lead == null) {
                return null;
            }
            FileNode node = (FileNode) lead.getLastPathComponent();
            return node.kind == Kind.ENTRY ? node.focused() : null;
        }

        /** The row under {@code y}, across the full width (FlatLaf paints wide selection). */
        private FileNode nodeAt(int y) {
            int row = tree.getClosestRowForLocation(0, y);
            Rectangle bounds = row < 0 ? null : tree.getRowBounds(row);
            if (bounds == null || y < bounds.y || y >= bounds.y + bounds.height) {
                return null;
            }
            return (FileNode) tree.getPathForRow(row).getLastPathComponent();
        }

        private void expandSilently(TreePath path) {
            silentExpand = true;
            try {
                tree.expandPath(path);
            } finally {
                silentExpand = false;
            }
        }

        private void scrollToRow(TreePath row) {
            Rectangle bounds = tree.getPathBounds(row);
            if (bounds != null) {
                tree.scrollRectToVisible(new Rectangle(0, bounds.y, 1, bounds.height));
            }
        }

        /** Drops {@code node} and everything below it from the path index. */
        private void forget(FileNode node) {
            for (Path path : node.chain) {
                if (nodes.get(path) == node) {
                    nodes.remove(path);
                }
            }
            for (int i = 0; i < node.getChildCount(); i++) {
                forget((FileNode) node.getChildAt(i));
            }
        }
    }

    /** Labels rows with names and file type icons; placeholders blank. */
    private static final class Renderer extends DefaultTreeCellRenderer {
        private final Icon folder = FolderIcons.plain();
        private final Icon file = FileTypeIcons.generic();
        private final Supplier<Set<String>> dataFolders;
        private final Supplier<Map<Path, GitChange.Kind>> statuses;

        Renderer(Supplier<Set<String>> dataFolders,
                 Supplier<Map<Path, GitChange.Kind>> statuses) {
            this.dataFolders = dataFolders;
            this.statuses = statuses;
        }

        @Override
        public java.awt.Component getTreeCellRendererComponent(JTree tree, Object value, boolean selected, boolean expanded,
                                                               boolean leaf, int row, boolean hasFocus) {
            super.getTreeCellRendererComponent(tree, value, selected, expanded, leaf, row, hasFocus);
            FileNode node = (FileNode) value;
            setFont(tree.getFont());
            setToolTipText(node.path == null ? null : node.path.toString());
            switch (node.kind) {
                case LOADING -> {
                    setIcon(null);
                    setForeground(UIManager.getColor("Label.disabledForeground"));
                }
                case PLACEHOLDER -> {
                    // A space keeps the row as tall as the others; the inline name field covers it.
                    setText(" ");
                    setIcon(node.directory ? folder : file);
                }
                case ROOT, ENTRY -> {
                    if (node.compact()) {
                        setText(compactLabel(node, selected));
                        List<String> ancestors = new ArrayList<>(ancestorNames(node));
                        node.chain.subList(0, node.chain.size() - 1).forEach(folder -> ancestors.add(FileNode.segmentName(folder)));
                        setIcon(FolderIcons.forFolder(FileNode.segmentName(node.path), ancestors, expanded));
                    } else if (node.directory) {
                        List<String> ancestors = ancestorNames(node);
                        setIcon(FolderIcons.forFolder(node.name, ancestors, expanded));
                        if (FolderIcons.isNamespace(node.name, ancestors)) {
                            setFont(tree.getFont().deriveFont(Font.BOLD));
                        } else if (FolderIcons.isMisspelled(node.name, ancestors, dataFolders.get())) {
                            setFont(tree.getFont().deriveFont(Font.ITALIC));
                        }
                    } else {
                        setIcon(FileTypeIcons.forName(node.name));
                    }
                    GitChange.Kind status = node.path == null ? null : statuses.get().get(node.path);
                    // A focused selection paints its own background; the status color would not read on it.
                    if (status != null && !(selected && tree.hasFocus())) {
                        setForeground(GitIcons.changeColor(status, FlatLaf.isLafDark()));
                    }
                }
            }
            return this;
        }

        /**
         * A compact row's label, {@code a/b/c}: namespaces bold and misspelled folders italic like plain rows, the
         * focused segment of a selected row underlined.
         */
        private String compactLabel(FileNode node, boolean selected) {
            StringBuilder html = new StringBuilder("<html><nobr>");
            List<String> names = new ArrayList<>(ancestorNames(node));
            for (int i = 0; i < node.chain.size(); i++) {
                String segment = FileNode.segmentName(node.chain.get(i));
                if (i > 0) {
                    html.append('/');
                }
                int style = segmentStyle(segment, names, dataFolders.get());
                boolean underline = selected && i == node.focus;
                html.append((style & Font.BOLD) != 0 ? "<b>" : "").append((style & Font.ITALIC) != 0 ? "<i>" : "")
                        .append(underline ? "<u>" : "").append(escape(segment)).append(underline ? "</u>" : "")
                        .append((style & Font.ITALIC) != 0 ? "</i>" : "").append((style & Font.BOLD) != 0 ? "</b>" : "");
                names.add(segment);
            }
            return html.append("</nobr></html>").toString();
        }

        /** The font style of a folder name: bold for a namespace, italic for a likely misspelled resource folder. */
        static int segmentStyle(String name, List<String> ancestors, Set<String> dataFolders) {
            if (FolderIcons.isNamespace(name, ancestors)) {
                return Font.BOLD;
            }
            return FolderIcons.isMisspelled(name, ancestors, dataFolders) ? Font.ITALIC : Font.PLAIN;
        }

        private static String escape(String text) {
            return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
        }

        /** Names of the folders above {@code node}, outermost first; the project folder itself (the hidden root) is left out. */
        static List<String> ancestorNames(FileNode node) {
            ArrayDeque<String> names = new ArrayDeque<>();
            for (TreeNode parent = node.getParent(); parent instanceof FileNode folder; parent = folder.getParent()) {
                if (folder.kind != Kind.ROOT) {
                    for (int i = folder.chain.size() - 1; i >= 0; i--) {
                        names.addFirst(FileNode.segmentName(folder.chain.get(i)));
                    }
                }
            }
            return List.copyOf(names);
        }
    }

    /** Drags entries out as files (into Explorer too), moves them on drop inside the tree, copies files dropped from outside. */
    private final class FilesTransferHandler extends TransferHandler {

        private final FileTree owner;

        FilesTransferHandler(FileTree owner) {
            this.owner = owner;
        }

        @Override
        public int getSourceActions(JComponent c) {
            return COPY_OR_MOVE;
        }

        @Override
        protected Transferable createTransferable(JComponent c) {
            List<Path> selected = owner.selectedPaths();
            if (selected.isEmpty() || owner.nameEditor.isActive()) {
                return null;
            }
            dragging = selected;
            List<File> files = selected.stream().map(Path::toFile).toList();
            return new Transferable() {
                @Override
                public DataFlavor[] getTransferDataFlavors() {
                    return new DataFlavor[]{DataFlavor.javaFileListFlavor};
                }

                @Override
                public boolean isDataFlavorSupported(DataFlavor flavor) {
                    return DataFlavor.javaFileListFlavor.equals(flavor);
                }

                @Override
                public Object getTransferData(DataFlavor flavor) {
                    return files;
                }
            };
        }

        @Override
        protected void exportDone(JComponent source, Transferable data, int action) {
            dragging = null;
        }

        @Override
        public boolean canImport(TransferSupport support) {
            if (!support.isDataFlavorSupported(DataFlavor.javaFileListFlavor)) {
                return false;
            }
            Path target = support.isDrop() ? dropTarget(support) : pasteTarget();
            if (target == null) {
                return false;
            }
            if (!support.isDrop()) {
                return true;
            }
            List<Path> sources = dragging;
            if (sources != null) {
                for (Path source : sources) {
                    if (target.startsWith(source)) {
                        return false;
                    }
                }
                boolean copy = support.getDropAction() == COPY;
                return copy || !sources.stream().allMatch(source -> target.equals(source.getParent()));
            }
            return true;
        }

        @Override
        public boolean importData(TransferSupport support) {
            if (!canImport(support)) {
                return false;
            }
            Path target = support.isDrop() ? dropTarget(support) : pasteTarget();
            List<Path> sources;
            try {
                @SuppressWarnings("unchecked")
                List<File> files = (List<File>) support.getTransferable().getTransferData(DataFlavor.javaFileListFlavor);
                sources = files.stream().map(File::toPath).toList();
            } catch (Exception e) {
                return false;
            }
            boolean move = support.isDrop() && dragging != null && support.getDropAction() == MOVE;
            // Let the drag finish before the presenter shows a confirmation dialog.
            SwingUtilities.invokeLater(() -> fire(move
                    ? l -> l.onMoveRequested(sources, target)
                    : l -> l.onCopyRequested(sources, target)));
            return true;
        }

        /** The folder a paste goes into: the selected folder, the folder of the selected file, or the top level. */
        private Path pasteTarget() {
            TreePath lead = owner.tree.getLeadSelectionPath();
            FileNode node = (FileNode) (lead == null ? owner.model.getRoot() : lead.getLastPathComponent());
            while (node != null && (node.kind == Kind.PLACEHOLDER || node.kind == Kind.LOADING || !node.directory)) {
                node = (FileNode) node.getParent();
            }
            return node == null ? null : node.path;
        }

        /** The folder a drop goes into:the folder under the pointer, the folder of the file under it, or the top level. */
        private Path dropTarget(TransferSupport support) {
            JTree.DropLocation location = (JTree.DropLocation) support.getDropLocation();
            TreePath row = location.getPath();
            FileNode node = (FileNode) (row == null ? owner.model.getRoot() : row.getLastPathComponent());
            while (node != null && (node.kind == Kind.PLACEHOLDER || node.kind == Kind.LOADING || !node.directory)) {
                node = (FileNode) node.getParent();
            }
            return node == null ? null : node.path;
        }
    }
}
