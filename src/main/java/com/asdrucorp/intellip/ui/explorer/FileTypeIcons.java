package com.asdrucorp.intellip.ui.explorer;

import com.formdev.flatlaf.FlatLaf;

import javax.swing.Icon;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Component;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.Shape;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Line2D;
import java.awt.geom.Path2D;
import java.awt.geom.RoundRectangle2D;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * 16×16 vector icons for files in the project tree, one per kind of file a pack holds, in the colors of the
 * JetBrains new UI icon set. The light or dark variant is picked when painting, so they follow theme switches.
 */
public final class FileTypeIcons {

    /** A color in the light and dark theme. */
    private record Tint(Color light, Color dark) {
        static Tint of(int light, int dark) {
            return new Tint(new Color(light), new Color(dark));
        }

        Color current() {
            return FlatLaf.isLafDark() ? dark : light;
        }
    }

    private static final Tint GREY = Tint.of(0x6C707E, 0xCED0D6);
    private static final Tint BLUE = Tint.of(0x3574F0, 0x548AF7);
    private static final Tint GREEN = Tint.of(0x208A3C, 0x5FB865);
    private static final Tint ORANGE = Tint.of(0xE66D17, 0xE08855);
    private static final Tint YELLOW = Tint.of(0xC27D04, 0xD6AE58);
    private static final Tint PURPLE = Tint.of(0x834DF0, 0xA571E6);
    private static final Tint RED = Tint.of(0xDB3B4B, 0xE55765);

    private static final Icon GENERIC = icon(GREY, FileTypeIcons::page);
    private static final Icon FUNCTION = icon(ORANGE, FileTypeIcons::function);
    private static final Icon JSON = icon(YELLOW, FileTypeIcons::braces);
    private static final Icon MCMETA = icon(PURPLE, FileTypeIcons::braces);
    private static final Icon IMAGE = icon(GREEN, FileTypeIcons::image);
    private static final Icon AUDIO = icon(BLUE, FileTypeIcons::note);
    private static final Icon NBT = icon(RED, FileTypeIcons::cube);
    private static final Icon TEXT = icon(GREY, FileTypeIcons::text);
    private static final Icon ARCHIVE = icon(GREY, FileTypeIcons::archive);

    private static final Map<String, Icon> BY_EXTENSION = Map.ofEntries(
            Map.entry("mcfunction", FUNCTION),
            Map.entry("json", JSON),
            Map.entry("jsonc", JSON),
            Map.entry("mcmeta", MCMETA),
            Map.entry("png", IMAGE),
            Map.entry("jpg", IMAGE),
            Map.entry("jpeg", IMAGE),
            Map.entry("gif", IMAGE),
            Map.entry("bmp", IMAGE),
            Map.entry("webp", IMAGE),
            Map.entry("tga", IMAGE),
            Map.entry("ogg", AUDIO),
            Map.entry("wav", AUDIO),
            Map.entry("mp3", AUDIO),
            Map.entry("flac", AUDIO),
            Map.entry("nbt", NBT),
            Map.entry("schem", NBT),
            Map.entry("txt", TEXT),
            Map.entry("md", TEXT),
            Map.entry("log", TEXT),
            Map.entry("properties", TEXT),
            Map.entry("zip", ARCHIVE),
            Map.entry("jar", ARCHIVE));

    private FileTypeIcons() {
    }

    /** The icon for a file named {@code name}, by its extension; a plain page for unknown kinds. */
    public static Icon forName(String name) {
        int dot = name.lastIndexOf('.');
        if (dot < 0 || dot == name.length() - 1) {
            return GENERIC;
        }
        return BY_EXTENSION.getOrDefault(name.substring(dot + 1).toLowerCase(Locale.ROOT), GENERIC);
    }

    /** A plain page, for files of unknown kind. */
    static Icon generic() {
        return GENERIC;
    }

    // --- shapes, all in a 16×16 box ---

    private static void page(Graphics2D g) {
        Path2D page = new Path2D.Float();
        page.moveTo(3.5, 1.5);
        page.lineTo(9.5, 1.5);
        page.lineTo(12.5, 4.5);
        page.lineTo(12.5, 14.5);
        page.lineTo(3.5, 14.5);
        page.closePath();
        page.moveTo(9.5, 1.5);
        page.lineTo(9.5, 4.5);
        page.lineTo(12.5, 4.5);
        g.draw(page);
    }

    /** A command prompt: a box with {@code >_}. */
    private static void function(Graphics2D g) {
        g.draw(new RoundRectangle2D.Float(1.5f, 2.5f, 13, 11, 3, 3));
        Path2D prompt = new Path2D.Float();
        prompt.moveTo(4.5, 5.5);
        prompt.lineTo(7, 8);
        prompt.lineTo(4.5, 10.5);
        prompt.moveTo(8.5, 10.5);
        prompt.lineTo(11.5, 10.5);
        g.setStroke(new BasicStroke(1.4f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.draw(prompt);
    }

    /** {@code { }}, like the JetBrains JSON icon. */
    private static void braces(Graphics2D g) {
        g.setStroke(new BasicStroke(1.4f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.draw(brace(false));
        g.draw(brace(true));
    }

    private static Shape brace(boolean right) {
        Function<Double, Double> x = value -> right ? 16 - value : value;
        Path2D brace = new Path2D.Double();
        brace.moveTo(x.apply(6.5), 2);
        brace.curveTo(x.apply(4.5), 2, x.apply(4.5), 3, x.apply(4.5), 4.5);
        brace.lineTo(x.apply(4.5), 6);
        brace.curveTo(x.apply(4.5), 7.3, x.apply(3.8), 8, x.apply(2.5), 8);
        brace.curveTo(x.apply(3.8), 8, x.apply(4.5), 8.7, x.apply(4.5), 10);
        brace.lineTo(x.apply(4.5), 11.5);
        brace.curveTo(x.apply(4.5), 13, x.apply(4.5), 14, x.apply(6.5), 14);
        return brace;
    }

    /** A picture: a frame with a hill and the sun. */
    private static void image(Graphics2D g) {
        RoundRectangle2D frame = new RoundRectangle2D.Float(1.5f, 2.5f, 13, 11, 3, 3);
        g.draw(frame);
        Path2D hills = new Path2D.Float();
        hills.moveTo(2, 12);
        hills.lineTo(6, 8);
        hills.lineTo(9, 11);
        hills.lineTo(10.5, 9.5);
        hills.lineTo(14, 13);
        g.draw(hills);
        g.fill(new Ellipse2D.Float(9.6f, 4.6f, 2.8f, 2.8f));
    }

    /** A music note. */
    private static void note(Graphics2D g) {
        g.fill(new Ellipse2D.Float(3.2f, 10, 5.2f, 3.8f));
        g.setStroke(new BasicStroke(1.4f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.draw(new Line2D.Float(8, 11.8f, 8, 2));
        Path2D flag = new Path2D.Float();
        flag.moveTo(8, 2);
        flag.curveTo(8.5, 4.5, 12.5, 4.5, 12, 8.5);
        g.draw(flag);
    }

    /** A block: an isometric cube, for structure files. */
    private static void cube(Graphics2D g) {
        Path2D cube = new Path2D.Float();
        cube.moveTo(8, 1.5);
        cube.lineTo(14, 4.5);
        cube.lineTo(14, 11.5);
        cube.lineTo(8, 14.5);
        cube.lineTo(2, 11.5);
        cube.lineTo(2, 4.5);
        cube.closePath();
        cube.moveTo(2, 4.5);
        cube.lineTo(8, 7.5);
        cube.lineTo(14, 4.5);
        cube.moveTo(8, 7.5);
        cube.lineTo(8, 14.5);
        g.draw(cube);
    }

    /** A page with lines of text. */
    private static void text(Graphics2D g) {
        page(g);
        g.draw(new Line2D.Float(5.5f, 7.5f, 10.5f, 7.5f));
        g.draw(new Line2D.Float(5.5f, 9.5f, 10.5f, 9.5f));
        g.draw(new Line2D.Float(5.5f, 11.5f, 8.5f, 11.5f));
    }

    /** A page with a zipper. */
    private static void archive(Graphics2D g) {
        page(g);
        for (float y = 3; y < 12; y += 2) {
            g.draw(new Line2D.Float(6, y, 7, y));
            g.draw(new Line2D.Float(7, y + 1, 8, y + 1));
        }
    }

    private static Icon icon(Tint tint, Consumer<Graphics2D> painter) {
        return new Icon() {
            @Override
            public void paintIcon(Component c, Graphics graphics, int x, int y) {
                Graphics2D g = (Graphics2D) graphics.create();
                try {
                    g.translate(x, y);
                    g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                    g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
                    g.setStroke(new BasicStroke(1.2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                    g.setColor(tint.current());
                    painter.accept(g);
                } finally {
                    g.dispose();
                }
            }

            @Override
            public int getIconWidth() {
                return 16;
            }

            @Override
            public int getIconHeight() {
                return 16;
            }
        };
    }
}
