package com.asdrucorp.intellip.ui.explorer;

import com.formdev.flatlaf.ui.FlatTreeUI;
import com.formdev.flatlaf.util.UIScale;

import javax.swing.JTree;
import javax.swing.plaf.basic.BasicTreeUI;
import javax.swing.tree.DefaultTreeModel;
import javax.swing.tree.TreePath;
import java.awt.Graphics;
import java.awt.Insets;
import java.awt.Rectangle;

/**
 * A tree without expand/collapse arrows: they are neither painted nor clickable, and rows are indented by depth
 * only. The UI is replaced on every theme change, so this survives switching between light and dark.
 */
final class HandlelessTree extends JTree {
    /** Pixels per level, unscaled; 0 keeps the look and feel's indent. */
    private int indent;

    HandlelessTree(DefaultTreeModel model) {
        super(model);
    }

    /** Indents each level by {@code pixels} (scaled for HiDPI), split between the two child indents of the UI. */
    void setIndent(int pixels) {
        indent = pixels;
        applyIndent();
    }

    private void applyIndent() {
        if (indent > 0 && getUI() instanceof BasicTreeUI basic) {
            int scaled = UIScale.scale(indent);
            basic.setLeftChildIndent(scaled / 2);
            basic.setRightChildIndent(scaled - scaled / 2);
            invalidate();
            revalidate();
            repaint();
        }
    }

    @Override
    public void updateUI() {
        setUI(new FlatTreeUI() {
            @Override
            protected boolean isLocationInExpandControl(TreePath path, int mouseX, int mouseY) {
                return false;
            }

            @Override
            protected void paintExpandControl(Graphics g, Rectangle clipBounds, Insets insets, Rectangle bounds,
                                              TreePath path, int row, boolean isExpanded, boolean hasBeenExpanded,
                                              boolean isLeaf) {
            }
        });
        applyIndent();
        invalidate();
    }
}
