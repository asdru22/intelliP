package com.asdrucorp.intellip.ui.explorer;

import com.asdrucorp.intellip.ui.VectorIcon;
import com.formdev.flatlaf.ui.FlatUIUtils;

import javax.swing.Icon;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Component;
import java.awt.Graphics2D;
import java.awt.geom.Arc2D;
import java.awt.geom.Line2D;
import java.awt.geom.Path2D;
import java.awt.geom.RoundRectangle2D;

/** Small vector icons for the project tree's toolbar, in the JetBrains style. Colors follow the current theme. */
final class ExplorerIcons {

    private ExplorerIcons() {
    }

    static Icon newFile() {
        return VectorIcon.of(g -> {
            Path2D page = new Path2D.Float();
            page.moveTo(8, 14.5);
            page.lineTo(3.5, 14.5);
            page.lineTo(3.5, 1.5);
            page.lineTo(8.5, 1.5);
            page.lineTo(11.5, 4.5);
            page.lineTo(11.5, 8);
            page.moveTo(8.5, 1.5);
            page.lineTo(8.5, 4.5);
            page.lineTo(11.5, 4.5);
            g.draw(page);
            plus(g);
        });
    }

    static Icon newFolder() {
        return VectorIcon.of(g -> {
            Path2D folder = new Path2D.Float();
            folder.moveTo(8, 13.5);
            folder.lineTo(1.5, 13.5);
            folder.lineTo(1.5, 2.5);
            folder.lineTo(5.5, 2.5);
            folder.lineTo(7, 4.5);
            folder.lineTo(14.5, 4.5);
            folder.lineTo(14.5, 8);
            g.draw(folder);
            plus(g);
        });
    }

    static Icon refresh() {
        return VectorIcon.of(g -> {
            g.draw(new Arc2D.Float(2.5f, 2.5f, 11, 11, 70, 290, Arc2D.OPEN));
            Path2D head = new Path2D.Float();
            head.moveTo(9.5, 0.8);
            head.lineTo(10.6, 3.2);
            head.lineTo(8.2, 4.5);
            g.draw(head);
        });
    }

    static Icon hide() {
        return VectorIcon.of(g -> g.draw(new Line2D.Float(3.5f, 8, 12.5f, 8)));
    }

    static Icon collapseAll() {
        return VectorIcon.of(g -> {
            Path2D arrows = new Path2D.Float();
            arrows.moveTo(4, 2.5);
            arrows.lineTo(8, 6.5);
            arrows.lineTo(12, 2.5);
            arrows.moveTo(4, 13.5);
            arrows.lineTo(8, 9.5);
            arrows.lineTo(12, 13.5);
            g.draw(arrows);
        });
    }

    /** Two side-by-side panes, the left one marked as the selected tab. */
    static Icon packTabs() {
        return VectorIcon.of(g -> {
            g.draw(new RoundRectangle2D.Float(1.5f, 2.5f, 13, 11, 2, 2));
            g.draw(new Line2D.Float(8, 2.5f, 8, 13.5f));
            g.setColor(FlatUIUtils.getUIColor("Component.focusColor", accent(g)));
            g.setStroke(new BasicStroke(1.6f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g.draw(new Line2D.Float(3, 5, 6.5f, 5));
        });
    }

    /** A green plus at the bottom right, drawn over an icon in the base color. */
    private static void plus(Graphics2D g) {
        g.setColor(accent(g));
        g.setStroke(new BasicStroke(1.6f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.draw(new Line2D.Float(12, 9, 12, 15));
        g.draw(new Line2D.Float(9, 12, 15, 12));
    }

    /** The accent color, falling back to the base color {@code g} holds. */
    private static Color accent(Graphics2D g) {
        return FlatUIUtils.getUIColor("Actions.Green", g.getColor());
    }
}
