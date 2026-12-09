package com.asdrucorp.intellip.ui.console;

import com.asdrucorp.intellip.ui.VectorIcon;

import javax.swing.Icon;
import java.awt.Color;
import java.awt.geom.Arc2D;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Line2D;
import java.awt.geom.Path2D;
import java.util.function.Supplier;

/** Small vector icons for the console's toolbar, in the JetBrains style. Colors follow the current theme. */
final class ConsoleIcons {

    private ConsoleIcons() {
    }

    static Icon clear() {
        return VectorIcon.of(g -> {
            Path2D can = new Path2D.Float();
            can.moveTo(4, 4.5);
            can.lineTo(5, 14.5);
            can.lineTo(11, 14.5);
            can.lineTo(12, 4.5);
            g.draw(can);
            g.draw(new Line2D.Float(2.5f, 4.5f, 13.5f, 4.5f));
            g.draw(new Line2D.Float(6.5f, 2, 9.5f, 2));
            g.draw(new Line2D.Float(6.8f, 7, 7.2f, 12));
            g.draw(new Line2D.Float(9.2f, 7, 8.8f, 12));
        });
    }

    static Icon scrollToEnd() {
        return VectorIcon.of(g -> {
            g.draw(new Line2D.Float(8, 2, 8, 11));
            Path2D head = new Path2D.Float();
            head.moveTo(4.5, 7.5);
            head.lineTo(8, 11);
            head.lineTo(11.5, 7.5);
            g.draw(head);
            g.draw(new Line2D.Float(3, 14, 13, 14));
        });
    }

    static Icon softWrap() {
        return VectorIcon.of(g -> {
            g.draw(new Line2D.Float(2, 3.5f, 14, 3.5f));
            Path2D wrap = new Path2D.Float();
            wrap.moveTo(2, 8);
            wrap.lineTo(12, 8);
            wrap.curveTo(15, 8, 15, 12.5, 12, 12.5);
            wrap.lineTo(8, 12.5);
            g.draw(wrap);
            Path2D head = new Path2D.Float();
            head.moveTo(10, 10.5);
            head.lineTo(8, 12.5);
            head.lineTo(10, 14.5);
            g.draw(head);
            g.draw(new Line2D.Float(2, 12.5f, 5, 12.5f));
        });
    }

    /** A circular arrow, like JetBrains' Rerun. */
    static Icon reload() {
        return VectorIcon.of(g -> {
            g.draw(new Arc2D.Float(2.5f, 2.5f, 11, 11, 90, 270, Arc2D.OPEN));
            Path2D head = new Path2D.Float();
            head.moveTo(6, 0.5);
            head.lineTo(8.2, 2.5);
            head.lineTo(6, 4.5);
            g.draw(head);
        });
    }

    static Icon hide() {
        return VectorIcon.of(g -> {
            g.draw(new Line2D.Float(3.5f, 8, 12.5f, 8));
        });
    }

    /** A filled dot, for the session indicator and the category toggles. */
    static Icon dot(Supplier<Color> color) {
        return VectorIcon.of(10, g -> {
            g.setColor(color.get());
            g.fill(new Ellipse2D.Float(2, 2, 6, 6));
        });
    }
}
