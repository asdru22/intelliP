package com.asdrucorp.intellip.ui.pixelart;

import javax.swing.JComponent;
import javax.swing.UIManager;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.Graphics;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.function.IntConsumer;
import java.util.function.IntSupplier;

/**
 * The edge between a sidebar and the canvas: a thin strip with the border line, dragged sideways to make the sidebar
 * wider or narrower.
 */
final class SidebarHandle extends JComponent {

    private static final int WIDTH = 5;

    /**
     * @param sidebarOnLeft whether the sidebar is left of the handle (dragging right widens it) or right of it
     * @param width         the sidebar's width now
     * @param resize        sets the sidebar's width; it keeps it within its own limits
     * @param done          called when the drag ends
     */
    SidebarHandle(boolean sidebarOnLeft, IntSupplier width, IntConsumer resize, Runnable done) {
        setCursor(Cursor.getPredefinedCursor(Cursor.E_RESIZE_CURSOR));
        setToolTipText("Drag to resize");
        MouseAdapter mouse = new MouseAdapter() {
            private int startX;
            private int startWidth;

            @Override
            public void mousePressed(MouseEvent e) {
                startX = e.getXOnScreen();
                startWidth = width.getAsInt();
            }

            @Override
            public void mouseDragged(MouseEvent e) {
                int delta = e.getXOnScreen() - startX;
                resize.accept(startWidth + (sidebarOnLeft ? delta : -delta));
            }

            @Override
            public void mouseReleased(MouseEvent e) {
                done.run();
            }
        };
        addMouseListener(mouse);
        addMouseMotionListener(mouse);
        this.sidebarOnLeft = sidebarOnLeft;
    }

    private final boolean sidebarOnLeft;

    @Override
    public Dimension getPreferredSize() {
        return new Dimension(WIDTH, 0);
    }

    @Override
    protected void paintComponent(Graphics g) {
        Color background = UIManager.getColor("Panel.background");
        g.setColor(background != null ? background : getBackground());
        g.fillRect(0, 0, getWidth(), getHeight());
        Color border = UIManager.getColor("Component.borderColor");
        g.setColor(border != null ? border : Color.GRAY);
        // The line sits on the canvas side, where the old border was.
        g.fillRect(sidebarOnLeft ? getWidth() - 1 : 0, 0, 1, getHeight());
    }
}
