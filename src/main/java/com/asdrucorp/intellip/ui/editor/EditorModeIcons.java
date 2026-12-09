package com.asdrucorp.intellip.ui.editor;

import com.asdrucorp.intellip.ui.VectorIcon;

import javax.swing.Icon;
import java.awt.geom.Line2D;
import java.awt.geom.Path2D;
import java.awt.geom.Rectangle2D;
import java.awt.geom.RoundRectangle2D;

/**
 * Vector icons for the switches in the editor tab's header (Text / Split / misode, Raw / Table), in the JetBrains style.
 * Colors follow the current theme.
 */
public final class EditorModeIcons {

    private EditorModeIcons() {
    }

    /** Editor only: a page with text lines. */
    public static Icon text() {
        return VectorIcon.of(g -> {
            g.draw(new RoundRectangle2D.Float(3.5f, 2.5f, 9, 11, 1.5f, 1.5f));
            g.draw(new Line2D.Float(5.5f, 6, 10.5f, 6));
            g.draw(new Line2D.Float(5.5f, 8.5f, 10.5f, 8.5f));
            g.draw(new Line2D.Float(5.5f, 11, 9, 11));
        });
    }

    /** Editor and misode side by side: two panes divided by a line. */
    public static Icon split() {
        return VectorIcon.of(g -> {
            g.draw(new RoundRectangle2D.Float(2, 2.5f, 12, 11, 1.5f, 1.5f));
            g.draw(new Line2D.Float(8, 3, 8, 13));
        });
    }

    /** misode only: a browser window with a title bar. */
    public static Icon misode() {
        return VectorIcon.of(g -> {
            g.draw(new RoundRectangle2D.Float(2, 2.5f, 12, 11, 1.5f, 1.5f));
            g.draw(new Line2D.Float(2, 5.5f, 14, 5.5f));
            g.draw(new Rectangle2D.Float(4, 7.5f, 3, 3));
            g.draw(new Line2D.Float(9, 8.5f, 12, 8.5f));
            g.draw(new Line2D.Float(9, 10.5f, 11, 10.5f));
        });
    }

    /** Blockbench only: a cube in isometric view. */
    public static Icon blockbench() {
        return VectorIcon.of(g -> {
            Path2D.Float outline = new Path2D.Float();
            outline.moveTo(8, 2);
            outline.lineTo(13.5f, 5);
            outline.lineTo(13.5f, 11);
            outline.lineTo(8, 14);
            outline.lineTo(2.5f, 11);
            outline.lineTo(2.5f, 5);
            outline.closePath();
            g.draw(outline);
            g.draw(new Line2D.Float(2.5f, 5, 8, 8));
            g.draw(new Line2D.Float(13.5f, 5, 8, 8));
            g.draw(new Line2D.Float(8, 8, 8, 14));
        });
    }

    /** A table: a frame with a header row and a key column. */
    public static Icon table() {
        return VectorIcon.of(g -> {
            g.draw(new RoundRectangle2D.Float(2, 2.5f, 12, 11, 1.5f, 1.5f));
            g.draw(new Line2D.Float(2, 6, 14, 6));
            g.draw(new Line2D.Float(2, 9.5f, 14, 9.5f));
            g.draw(new Line2D.Float(6, 2.5f, 6, 13.5f));
        });
    }

    /** A structured list: rows with bullets. */
    public static Icon structured() {
        return VectorIcon.of(g -> {
            for (float y : new float[]{4, 8, 12}) {
                g.fill(new Rectangle2D.Float(2.5f, y - 1, 2, 2));
                g.draw(new Line2D.Float(6.5f, y, 13.5f, y));
            }
        });
    }
}
