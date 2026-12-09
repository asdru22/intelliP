package com.asdrucorp.intellip.ui.settings;

import com.asdrucorp.intellip.ui.VectorIcon;

import javax.swing.Icon;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Path2D;

/** The gear icon of the Settings button and tab, in the JetBrains style. Its color follows the current theme. */
public final class SettingsIcons {

    private static final int TEETH = 8;

    private SettingsIcons() {
    }

    /** A gear with eight teeth and a hole, drawn as an outline. */
    public static Icon gear() {
        return VectorIcon.of(g -> {
            g.draw(outline(8, 8, 6.6, 4.9));
            g.draw(new Ellipse2D.Double(8 - 2, 8 - 2, 4, 4));
        });
    }

    /** The gear's outline: each tooth is a flat top at {@code outer}, the gaps between them lie on {@code inner}. */
    private static Path2D outline(double cx, double cy, double outer, double inner) {
        Path2D path = new Path2D.Double();
        double step = 2 * Math.PI / TEETH;
        for (int i = 0; i < TEETH; i++) {
            double a = i * step - Math.PI / 2;
            double[] angles = {a - step * 0.32, a - step * 0.18, a + step * 0.18, a + step * 0.32};
            double[] radii = {inner, outer, outer, inner};
            for (int j = 0; j < angles.length; j++) {
                double px = cx + Math.cos(angles[j]) * radii[j];
                double py = cy + Math.sin(angles[j]) * radii[j];
                if (i == 0 && j == 0) {
                    path.moveTo(px, py);
                } else {
                    path.lineTo(px, py);
                }
            }
            double gap = a + step * 0.5;
            path.quadTo(cx + Math.cos(gap) * inner * 1.04, cy + Math.sin(gap) * inner * 1.04,
                    cx + Math.cos(a + step * 0.68) * inner, cy + Math.sin(a + step * 0.68) * inner);
        }
        path.closePath();
        return path;
    }
}
