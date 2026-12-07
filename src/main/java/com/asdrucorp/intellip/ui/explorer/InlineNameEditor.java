package com.asdrucorp.intellip.ui.explorer;

import com.formdev.flatlaf.ui.FlatUIUtils;

import javax.swing.AbstractAction;
import javax.swing.BorderFactory;
import javax.swing.Icon;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JTextField;
import javax.swing.JTree;
import javax.swing.KeyStroke;
import javax.swing.Popup;
import javax.swing.PopupFactory;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import javax.swing.border.Border;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.event.TreeExpansionEvent;
import javax.swing.event.TreeExpansionListener;
import javax.swing.event.TreeModelEvent;
import javax.swing.event.TreeModelListener;
import javax.swing.text.BadLocationException;
import javax.swing.tree.TreeNode;
import javax.swing.tree.TreePath;
import java.awt.Color;
import java.awt.Component;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.event.ActionEvent;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.awt.event.KeyEvent;
import java.awt.geom.Rectangle2D;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * VS Code's inline name box: a text field laid over one row of the tree. Enter commits (unless the name is
 * invalid), Escape cancels, clicking elsewhere commits a valid name and cancels an invalid one. Problems are shown
 * in a small box under the field while typing.
 */
final class InlineNameEditor {

    private final JTree tree;
    private final JTextField field = new SuffixField();
    private final JLabel message = new JLabel();

    private TreePath path;
    private Function<String, String> validator;
    private Function<String, String> suffixer;
    /** Greyed text drawn after the typed name: the extension that will be added. */
    private String suffix = "";
    private Consumer<String> onCommit;
    private Runnable onCancel;
    private Popup popup;
    private String problem;
    private boolean active;

    InlineNameEditor(JTree tree) {
        this.tree = tree;
        field.getInputMap(JComponent.WHEN_FOCUSED).put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0), "commit");
        field.getInputMap(JComponent.WHEN_FOCUSED).put(KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), "cancel");
        field.getActionMap().put("commit", action(() -> {
            if (problem == null) {
                finish(true);
                tree.requestFocusInWindow();
            }
        }));
        field.getActionMap().put("cancel", action(() -> {
            finish(false);
            tree.requestFocusInWindow();
        }));
        field.getDocument().addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(DocumentEvent e) {
                validate();
            }

            @Override
            public void removeUpdate(DocumentEvent e) {
                validate();
            }

            @Override
            public void changedUpdate(DocumentEvent e) {
            }
        });
        field.addFocusListener(new FocusAdapter() {
            @Override
            public void focusLost(FocusEvent e) {
                if (active && !e.isTemporary()) {
                    finish(problem == null);
                }
            }
        });
        tree.getModel().addTreeModelListener(new TreeModelListener() {
            @Override
            public void treeNodesChanged(TreeModelEvent e) {
                repositionLater();
            }

            @Override
            public void treeNodesInserted(TreeModelEvent e) {
                repositionLater();
            }

            @Override
            public void treeNodesRemoved(TreeModelEvent e) {
                repositionLater();
            }

            @Override
            public void treeStructureChanged(TreeModelEvent e) {
                repositionLater();
            }
        });
        tree.addTreeExpansionListener(new TreeExpansionListener() {
            @Override
            public void treeExpanded(TreeExpansionEvent event) {
                repositionLater();
            }

            @Override
            public void treeCollapsed(TreeExpansionEvent event) {
                repositionLater();
            }
        });
        tree.addComponentListener(new ComponentAdapter() {
            @Override
            public void componentResized(ComponentEvent e) {
                repositionLater();
            }
        });
    }

    boolean isActive() {
        return active;
    }

    /**
     * Shows the field over {@code row} with {@code text}, selecting its first {@code selectionEnd} characters.
     *
     * @param validator the problem with a name, or {@code null}
     * @param suffixer  the greyed text to show after a name (the extension that will be added), or {@code ""}
     * @param onCommit  receives the typed name; not called for a blank name (that cancels)
     */
    void begin(TreePath row, String text, int selectionEnd, Function<String, String> validator,
               Function<String, String> suffixer, Consumer<String> onCommit, Runnable onCancel) {
        finish(false);
        this.path = row;
        this.validator = validator;
        this.suffixer = suffixer;
        this.suffix = "";
        this.onCommit = onCommit;
        this.onCancel = onCancel;
        this.problem = null;
        SwingUtilities.updateComponentTreeUI(field);
        field.setText(text);
        active = true;
        tree.add(field);
        reposition();
        if (!active) {
            return;
        }
        field.requestFocusInWindow();
        field.select(0, selectionEnd);
        validate();
    }

    /** Ends editing without committing. */
    void cancel() {
        finish(false);
    }

    private void finish(boolean commit) {
        if (!active) {
            return;
        }
        active = false;
        hideMessage();
        tree.remove(field);
        tree.repaint();
        String text = field.getText();
        if (commit && !text.isBlank()) {
            onCommit.accept(text);
        } else {
            onCancel.run();
        }
    }

    private void validate() {
        if (!active) {
            return;
        }
        String text = field.getText();
        suffix = text.isBlank() ? "" : suffixer.apply(text);
        field.repaint();
        problem = text.isBlank() ? null : validator.apply(text);
        field.putClientProperty("JComponent.outline", problem == null ? null : "error");
        field.setBorder(border());
        hideMessage();
        if (problem != null && field.isShowing()) {
            message.setText(problem);
            message.setOpaque(true);
            message.setBackground(color("ToolTip.background", Color.DARK_GRAY));
            message.setForeground(color("ToolTip.foreground", Color.WHITE));
            message.setBorder(BorderFactory.createCompoundBorder(
                    BorderFactory.createLineBorder(errorColor()), BorderFactory.createEmptyBorder(3, 6, 3, 6)));
            Point below = new Point(0, field.getHeight());
            SwingUtilities.convertPointToScreen(below, field);
            popup = PopupFactory.getSharedInstance().getPopup(tree, message, below.x, below.y);
            popup.show();
        }
    }

    private void hideMessage() {
        if (popup != null) {
            popup.hide();
            popup = null;
        }
    }

    private void repositionLater() {
        if (active) {
            SwingUtilities.invokeLater(this::reposition);
        }
    }

    private void reposition() {
        if (!active) {
            return;
        }
        if (!isInTree(path)) {
            finish(false);
            return;
        }
        Rectangle row = tree.getPathBounds(path);
        if (row == null) {
            finish(false);
            return;
        }
        int textX = row.x;
        Component renderer = tree.getCellRenderer().getTreeCellRendererComponent(tree, path.getLastPathComponent(),
                false, tree.isExpanded(path), tree.getModel().isLeaf(path.getLastPathComponent()),
                tree.getRowForPath(path), false);
        if (renderer instanceof JLabel label && label.getIcon() != null) {
            Icon icon = label.getIcon();
            textX += label.getInsets().left + icon.getIconWidth() + label.getIconTextGap();
        }
        Rectangle visible = tree.getVisibleRect();
        int x = textX - 3;
        int width = Math.max(120, visible.x + visible.width - x - 4);
        field.setBounds(x, row.y, width, row.height);
        field.revalidate();
        tree.repaint();
        if (popup != null) {
            validate();
        }
    }

    private boolean isInTree(TreePath candidate) {
        Object root = tree.getModel().getRoot();
        TreeNode node = (TreeNode) candidate.getLastPathComponent();
        while (node != null) {
            if (node == root) {
                return true;
            }
            node = node.getParent();
        }
        return false;
    }

    private Border border() {
        Color line = problem == null ? color("Component.focusedBorderColor", Color.BLUE) : errorColor();
        return BorderFactory.createCompoundBorder(BorderFactory.createLineBorder(line),
                BorderFactory.createEmptyBorder(0, 2, 0, 2));
    }

    private static Color errorColor() {
        return color("Actions.Red", Color.RED);
    }

    private static Color color(String key, Color fallback) {
        Color color = UIManager.getColor(key);
        return color == null ? fallback : color;
    }

    /** A text field that draws {@link #suffix} greyed right after its text, like an inline completion. */
    private final class SuffixField extends JTextField {
        @Override
        protected void paintComponent(Graphics g) {
            super.paintComponent(g);
            if (suffix.isEmpty() || getText().isEmpty()) {
                return;
            }
            try {
                Rectangle2D end = modelToView2D(getDocument().getLength());
                if (end == null) {
                    return;
                }
                Graphics2D g2 = (Graphics2D) g.create();
                try {
                    g2.setFont(getFont());
                    g2.setColor(color("TextField.placeholderForeground", color("Label.disabledForeground", Color.GRAY)));
                    FontMetrics metrics = g2.getFontMetrics();
                    int baseline = (int) Math.round(end.getY() + (end.getHeight() - metrics.getHeight()) / 2 + metrics.getAscent());
                    FlatUIUtils.drawString(this, g2, suffix, (int) Math.round(end.getX()) + 1, baseline);
                } finally {
                    g2.dispose();
                }
            } catch (BadLocationException e) {
                // the document changed while painting; the next paint draws it
            }
        }
    }

    private static AbstractAction action(Runnable runnable) {
        return new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                runnable.run();
            }
        };
    }
}
