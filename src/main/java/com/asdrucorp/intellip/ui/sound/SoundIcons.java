package com.asdrucorp.intellip.ui.sound;

import com.asdrucorp.intellip.ui.VectorIcon;

import javax.swing.Icon;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.geom.Arc2D;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Line2D;
import java.awt.geom.Path2D;
import java.awt.geom.Rectangle2D;

/** The 16×16 icons of the sound player, drawn in the JetBrains style; play is green like JetBrains' Run. */
final class SoundIcons {

    private static final Color RUN_GREEN = new Color(0x59A869);

    private SoundIcons() {
    }

    static Icon play() {
        return VectorIcon.of((g, c) -> {
            Path2D triangle = new Path2D.Double();
            triangle.moveTo(4, 2.5);
            triangle.lineTo(13, 8);
            triangle.lineTo(4, 13.5);
            triangle.closePath();
            g.setColor(VectorIcon.whenEnabled(c, RUN_GREEN));
            g.fill(triangle);
        });
    }

    static Icon pause() {
        return VectorIcon.of((g, c) -> {
            g.fill(new Rectangle2D.Double(3.5, 3, 3, 10));
            g.fill(new Rectangle2D.Double(9.5, 3, 3, 10));
        });
    }

    static Icon stop() {
        return VectorIcon.of((g, c) -> {
            g.setColor(VectorIcon.whenEnabled(c, new Color(0xDB5860)));
            g.fill(new Rectangle2D.Double(3.5, 3.5, 9, 9));
        });
    }

    static Icon loop() {
        return VectorIcon.of((g, c) -> {
            Path2D top = new Path2D.Double();
            top.moveTo(2.5, 9);
            top.lineTo(2.5, 6.5);
            top.quadTo(2.5, 4.5, 4.5, 4.5);
            top.lineTo(12, 4.5);
            g.draw(top);
            g.draw(new Line2D.Double(10, 2.5, 12, 4.5));
            g.draw(new Line2D.Double(10, 6.5, 12, 4.5));
            Path2D bottom = new Path2D.Double();
            bottom.moveTo(13.5, 7);
            bottom.lineTo(13.5, 9.5);
            bottom.quadTo(13.5, 11.5, 11.5, 11.5);
            bottom.lineTo(4, 11.5);
            g.draw(bottom);
            g.draw(new Line2D.Double(6, 9.5, 4, 11.5));
            g.draw(new Line2D.Double(6, 13.5, 4, 11.5));
        });
    }

    static Icon volume() {
        return VectorIcon.of((g, c) -> {
            Path2D speaker = new Path2D.Double();
            speaker.moveTo(2.5, 6);
            speaker.lineTo(5, 6);
            speaker.lineTo(8.5, 3);
            speaker.lineTo(8.5, 13);
            speaker.lineTo(5, 10);
            speaker.lineTo(2.5, 10);
            speaker.closePath();
            g.draw(speaker);
            g.draw(new Arc2D.Double(7, 5, 5, 6, -50, 100, Arc2D.OPEN));
            g.draw(new Arc2D.Double(6.5, 2.5, 8, 11, -50, 100, Arc2D.OPEN));
        });
    }

    /** A plus, green like JetBrains' Add. */
    static Icon add() {
        return VectorIcon.of((g, c) -> {
            g.setColor(VectorIcon.whenEnabled(c, RUN_GREEN));
            g.setStroke(new BasicStroke(1.6f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g.draw(new Line2D.Double(8, 3, 8, 13));
            g.draw(new Line2D.Double(3, 8, 13, 8));
        });
    }

    static Icon remove() {
        return VectorIcon.of((g, c) -> {
            g.setStroke(new BasicStroke(1.6f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g.draw(new Line2D.Double(3, 8, 13, 8));
        });
    }

    /** A sound event: a musical note, purple. */
    static Icon event() {
        return VectorIcon.of((g, c) -> {
            g.setColor(VectorIcon.whenEnabled(c, new Color(0x9876AA)));
            g.fill(new Ellipse2D.Double(3, 10, 4.5, 3.5));
            g.fill(new Ellipse2D.Double(9, 8.5, 4.5, 3.5));
            g.draw(new Line2D.Double(7, 11.5, 7, 3.5));
            g.draw(new Line2D.Double(13, 10, 13, 2.5));
            g.draw(new Line2D.Double(7, 3.5, 13, 2.5));
        });
    }

    /** A sound file: a waveform, blue. */
    static Icon file() {
        return VectorIcon.of((g, c) -> {
            g.setColor(VectorIcon.whenEnabled(c, new Color(0x3592C4)));
            double[] heights = {2, 5, 9, 6, 10, 4, 7, 3};
            for (int i = 0; i < heights.length; i++) {
                double x = 2 + i * 1.7;
                g.draw(new Line2D.Double(x, 8 - heights[i] / 2, x, 8 + heights[i] / 2));
            }
        });
    }
}
