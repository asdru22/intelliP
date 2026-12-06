package com.asdrucorp.intellip.ui.explorer;

import com.formdev.flatlaf.FlatLaf;
import com.formdev.flatlaf.icons.FlatTreeClosedIcon;
import com.formdev.flatlaf.icons.FlatTreeOpenIcon;

import javax.swing.Icon;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Component;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.Area;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Line2D;
import java.awt.geom.Path2D;
import java.awt.geom.Rectangle2D;
import java.awt.geom.RoundRectangle2D;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

/**
 * 16×16 folder icons for the project tree: a colored folder with a white symbol on it, one per kind of resource a pack
 * keeps in it (a chest for loot tables, a star for advancements, a grid for recipes …), so a folder's job shows at a
 * glance. Folders of no known kind keep the look and feel's plain folder.
 */
final class FolderIcons {

    private static final Icon PLAIN_CLOSED = new FlatTreeClosedIcon();
    private static final Icon PLAIN_OPEN = new FlatTreeOpenIcon();

    private static final Map<FolderKind, Icon[]> ICONS = new EnumMap<>(FolderKind.class);

    static {
        add(FolderKind.DATA, 0x4F7CCB, FolderIcons::cylinder);
        add(FolderKind.ASSETS, 0x3E9A8E, FolderIcons::picture);
        add(FolderKind.NAMESPACE, 0x5BAA4C, FolderIcons::creeper);
        add(FolderKind.FUNCTION, 0xE0793A, FolderIcons::prompt);
        add(FolderKind.ADVANCEMENT, 0xD9A21B, FolderIcons::star);
        add(FolderKind.RECIPE, 0xB3722F, FolderIcons::grid);
        add(FolderKind.LOOT_TABLE, 0xA0652A, FolderIcons::chest);
        add(FolderKind.PREDICATE, 0x6C7BD6, FolderIcons::funnel);
        add(FolderKind.ITEM_MODIFIER, 0x8C6BD6, FolderIcons::sliders);
        add(FolderKind.STRUCTURE, 0xD65A5A, FolderIcons::house);
        add(FolderKind.TAGS, 0x7D8590, FolderIcons::tag);
        add(FolderKind.DIMENSION, 0x7A4FC9, FolderIcons::portal);
        add(FolderKind.WORLDGEN, 0x4FA35B, FolderIcons::mountains);
        add(FolderKind.ENCHANTMENT, 0xA66BE0, FolderIcons::sparkle);
        add(FolderKind.DAMAGE_TYPE, 0xD94B5F, FolderIcons::heart);
        add(FolderKind.CHAT_TYPE, 0x3FA0C4, FolderIcons::bubble);
        add(FolderKind.JUKEBOX_SONG, 0xCC5FA0, FolderIcons::note);
        add(FolderKind.TRIM, 0x5F8FA8, FolderIcons::shield);
        add(FolderKind.BANNER_PATTERN, 0xC96C3F, FolderIcons::flag);
        add(FolderKind.PAINTING, 0x9A7B4F, FolderIcons::picture);
        add(FolderKind.TEXTURES, 0xC24BC9, FolderIcons::checker);
        add(FolderKind.MODELS, 0x4A8FD9, FolderIcons::cube);
        add(FolderKind.BLOCKSTATES, 0x5A6FCF, FolderIcons::cube);
        add(FolderKind.ITEMS, 0xC9A227, FolderIcons::diamond);
        add(FolderKind.SOUNDS, 0x3E7FD0, FolderIcons::note);
        add(FolderKind.LANG, 0x2F9E8F, FolderIcons::globe);
        add(FolderKind.FONT, 0x8A8F98, FolderIcons::letter);
        add(FolderKind.SHADERS, 0xD9892B, FolderIcons::sun);
        add(FolderKind.PARTICLES, 0x39A9C9, FolderIcons::dots);
        add(FolderKind.ATLASES, 0x6E9E3B, FolderIcons::grid);
        add(FolderKind.EQUIPMENT, 0x7A8CA8, FolderIcons::shield);
    }

    private FolderIcons() {
    }

    /**
     * The icon for a folder.
     *
     * @param name      the folder's name
     * @param ancestors the names of the folders above it, outermost first
     */
    static Icon forFolder(String name, List<String> ancestors, boolean expanded) {
        FolderKind kind = FolderKind.of(name, ancestors);
        if (kind == null) {
            return expanded ? PLAIN_OPEN : PLAIN_CLOSED;
        }
        return ICONS.get(kind)[expanded ? 1 : 0];
    }

    /** The plain closed folder. */
    static Icon plain() {
        return PLAIN_CLOSED;
    }

    private static void add(FolderKind kind, int rgb, Consumer<Graphics2D> glyph) {
        Color color = new Color(rgb);
        ICONS.put(kind, new Icon[]{folder(color, glyph, false), folder(color, glyph, true)});
    }

    // --- folder body ---

    private static Icon folder(Color color, Consumer<Graphics2D> glyph, boolean open) {
        return new Icon() {
            @Override
            public void paintIcon(Component c, Graphics graphics, int x, int y) {
                Graphics2D g = (Graphics2D) graphics.create();
                try {
                    g.translate(x, y);
                    g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                    g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
                    g.setStroke(new BasicStroke(1f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                    g.setColor(color);
                    Path2D back = new Path2D.Float();
                    back.moveTo(1.5, 13.5);
                    back.lineTo(1.5, 3);
                    back.lineTo(6, 3);
                    back.lineTo(7.5, 4.5);
                    back.lineTo(14.5, 4.5);
                    back.lineTo(14.5, 13.5);
                    back.closePath();
                    if (open) {
                        g.setColor(color.darker());
                        g.fill(back);
                        g.draw(back);
                        Path2D front = new Path2D.Float();
                        front.moveTo(0.8, 13.5);
                        front.lineTo(3, 6.5);
                        front.lineTo(15.5, 6.5);
                        front.lineTo(13.3, 13.5);
                        front.closePath();
                        g.setColor(color);
                        g.fill(front);
                        g.draw(front);
                        g.translate(8.5, 10);
                        g.scale(0.8, 0.8);
                    } else {
                        g.fill(back);
                        g.draw(back);
                        g.translate(8, 9);
                    }
                    g.setColor(FlatLaf.isLafDark() ? new Color(0x2B2D30) : Color.WHITE);
                    g.setStroke(new BasicStroke(1.1f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                    glyph.accept(g);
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

    // --- glyphs, drawn around (0, 0) in a box of about 7×6 ---

    /** A creeper's face: two square eyes and the frowning mouth, in pixels. */
    private static void creeper(Graphics2D g) {
        g.fill(new Rectangle2D.Float(-3, -3, 2, 2));
        g.fill(new Rectangle2D.Float(1, -3, 2, 2));
        Area mouth = new Area(new Rectangle2D.Float(-1, -1, 2, 1.5f));
        mouth.add(new Area(new Rectangle2D.Float(-2, 0.5f, 4, 2.5f)));
        mouth.subtract(new Area(new Rectangle2D.Float(-1, 1.5f, 2, 1.5f)));
        g.fill(mouth);
    }

    /** Whether {@code name} is a namespace folder, which the tree shows in bold. */
    static boolean isNamespace(String name, List<String> ancestors) {
        return FolderKind.of(name, ancestors) == FolderKind.NAMESPACE;
    }

    /**
     * Whether {@code name} is a likely misspelled resource folder below a namespace, which the tree shows in italic.
     *
     * @param dataFolders what the active version reads below {@code data/<namespace>/}, or null when not known yet
     */
    static boolean isMisspelled(String name, List<String> ancestors, Set<String> dataFolders) {
        return FolderKind.isMisspelled(name, ancestors, dataFolders);
    }

    private static void cylinder(Graphics2D g) {
        g.draw(new Ellipse2D.Float(-3, -3, 6, 2.4f));
        g.draw(new Line2D.Float(-3, -1.8f, -3, 1.8f));
        g.draw(new Line2D.Float(3, -1.8f, 3, 1.8f));
        g.draw(new java.awt.geom.Arc2D.Float(-3, 0.6f, 6, 2.4f, 180, 180, java.awt.geom.Arc2D.OPEN));
    }

    private static void picture(Graphics2D g) {
        Path2D hills = new Path2D.Float();
        hills.moveTo(-3.5, 3);
        hills.lineTo(-1, 0);
        hills.lineTo(0.5, 1.8);
        hills.lineTo(1.5, 0.8);
        hills.lineTo(3.5, 3);
        g.draw(hills);
        g.fill(new Ellipse2D.Float(1.2f, -3, 2, 2));
    }

    private static void prompt(Graphics2D g) {
        Path2D chevron = new Path2D.Float();
        chevron.moveTo(-3.2, -2);
        chevron.lineTo(-0.7, 0);
        chevron.lineTo(-3.2, 2);
        g.draw(chevron);
        g.draw(new Line2D.Float(0.5f, 2, 3.3f, 2));
    }

    private static void star(Graphics2D g) {
        Path2D star = new Path2D.Float();
        for (int i = 0; i < 10; i++) {
            double radius = i % 2 == 0 ? 3.6 : 1.5;
            double angle = -Math.PI / 2 + i * Math.PI / 5;
            double px = Math.cos(angle) * radius;
            double py = Math.sin(angle) * radius;
            if (i == 0) {
                star.moveTo(px, py);
            } else {
                star.lineTo(px, py);
            }
        }
        star.closePath();
        g.fill(star);
    }

    private static void grid(Graphics2D g) {
        g.draw(new Rectangle2D.Float(-3, -3, 6, 6));
        g.draw(new Line2D.Float(-1, -3, -1, 3));
        g.draw(new Line2D.Float(1, -3, 1, 3));
        g.draw(new Line2D.Float(-3, -1, 3, -1));
        g.draw(new Line2D.Float(-3, 1, 3, 1));
    }

    private static void chest(Graphics2D g) {
        g.draw(new Rectangle2D.Float(-3.3f, -2.6f, 6.6f, 5.6f));
        g.draw(new Line2D.Float(-3.3f, -0.4f, 3.3f, -0.4f));
        g.fill(new Rectangle2D.Float(-0.8f, -1.2f, 1.6f, 2.2f));
    }

    private static void funnel(Graphics2D g) {
        Path2D funnel = new Path2D.Float();
        funnel.moveTo(-3.3, -3);
        funnel.lineTo(3.3, -3);
        funnel.lineTo(0.7, 0.2);
        funnel.lineTo(0.7, 3);
        funnel.lineTo(-0.7, 2);
        funnel.lineTo(-0.7, 0.2);
        funnel.closePath();
        g.fill(funnel);
    }

    private static void sliders(Graphics2D g) {
        float[] knobs = {-1.5f, 1.5f, -0.5f};
        for (int i = 0; i < 3; i++) {
            float y = -2.2f + i * 2.2f;
            g.draw(new Line2D.Float(-3.3f, y, 3.3f, y));
            g.fill(new Ellipse2D.Float(knobs[i] - 1, y - 1, 2, 2));
        }
    }

    private static void house(Graphics2D g) {
        Path2D house = new Path2D.Float();
        house.moveTo(-3.3, 0);
        house.lineTo(0, -3.2);
        house.lineTo(3.3, 0);
        house.moveTo(-2.4, -0.6);
        house.lineTo(-2.4, 3);
        house.lineTo(2.4, 3);
        house.lineTo(2.4, -0.6);
        g.draw(house);
    }

    private static void tag(Graphics2D g) {
        Path2D tag = new Path2D.Float();
        tag.moveTo(-3.3, -2.5);
        tag.lineTo(1, -2.5);
        tag.lineTo(3.4, 0);
        tag.lineTo(1, 2.5);
        tag.lineTo(-3.3, 2.5);
        tag.closePath();
        g.draw(tag);
        g.fill(new Ellipse2D.Float(-2.3f, -0.8f, 1.6f, 1.6f));
    }

    private static void portal(Graphics2D g) {
        g.draw(new RoundRectangle2D.Float(-2.5f, -3.2f, 5, 6.4f, 1, 1));
        g.fill(new Rectangle2D.Float(-1.1f, -1.8f, 2.2f, 3.6f));
    }

    private static void mountains(Graphics2D g) {
        Path2D peaks = new Path2D.Float();
        peaks.moveTo(-3.8, 3);
        peaks.lineTo(-1, -1.2);
        peaks.lineTo(0.6, 1.2);
        peaks.lineTo(1.8, -2.4);
        peaks.lineTo(3.8, 3);
        peaks.closePath();
        g.fill(peaks);
    }

    private static void sparkle(Graphics2D g) {
        Path2D spark = new Path2D.Float();
        spark.moveTo(0, -3.4);
        spark.lineTo(0.9, -0.9);
        spark.lineTo(3.4, 0);
        spark.lineTo(0.9, 0.9);
        spark.lineTo(0, 3.4);
        spark.lineTo(-0.9, 0.9);
        spark.lineTo(-3.4, 0);
        spark.lineTo(-0.9, -0.9);
        spark.closePath();
        g.fill(spark);
    }

    private static void heart(Graphics2D g) {
        g.fill(new Ellipse2D.Float(-3.3f, -3, 3.4f, 3.4f));
        g.fill(new Ellipse2D.Float(-0.1f, -3, 3.4f, 3.4f));
        Path2D tip = new Path2D.Float();
        tip.moveTo(-3.2, -0.6);
        tip.lineTo(3.2, -0.6);
        tip.lineTo(0, 3.2);
        tip.closePath();
        g.fill(tip);
    }

    private static void bubble(Graphics2D g) {
        g.fill(new RoundRectangle2D.Float(-3.4f, -3, 6.8f, 4.8f, 2, 2));
        Path2D tail = new Path2D.Float();
        tail.moveTo(-1.8, 1);
        tail.lineTo(-2.4, 3.2);
        tail.lineTo(0.2, 1);
        tail.closePath();
        g.fill(tail);
    }

    private static void note(Graphics2D g) {
        g.fill(new Ellipse2D.Float(-2.8f, 0.8f, 3.4f, 2.6f));
        g.draw(new Line2D.Float(0.4f, 2, 0.4f, -3));
        g.draw(new Line2D.Float(0.4f, -3, 3, -1.6f));
    }

    private static void shield(Graphics2D g) {
        Path2D shield = new Path2D.Float();
        shield.moveTo(-3, -3);
        shield.lineTo(3, -3);
        shield.lineTo(3, 0.4);
        shield.lineTo(0, 3.4);
        shield.lineTo(-3, 0.4);
        shield.closePath();
        g.fill(shield);
    }

    private static void flag(Graphics2D g) {
        g.draw(new Line2D.Float(-2.6f, -3.2f, -2.6f, 3.2f));
        Path2D cloth = new Path2D.Float();
        cloth.moveTo(-2.6, -3);
        cloth.lineTo(3.2, -3);
        cloth.lineTo(1.6, -1);
        cloth.lineTo(3.2, 1);
        cloth.lineTo(-2.6, 1);
        cloth.closePath();
        g.fill(cloth);
    }

    private static void checker(Graphics2D g) {
        g.fill(new Rectangle2D.Float(-3, -3, 3, 3));
        g.fill(new Rectangle2D.Float(0, 0, 3, 3));
        g.draw(new Rectangle2D.Float(-3, -3, 6, 6));
    }

    private static void cube(Graphics2D g) {
        Path2D cube = new Path2D.Float();
        cube.moveTo(0, -3.3);
        cube.lineTo(3.2, -1.6);
        cube.lineTo(3.2, 1.6);
        cube.lineTo(0, 3.3);
        cube.lineTo(-3.2, 1.6);
        cube.lineTo(-3.2, -1.6);
        cube.closePath();
        cube.moveTo(-3.2, -1.6);
        cube.lineTo(0, 0);
        cube.lineTo(3.2, -1.6);
        cube.moveTo(0, 0);
        cube.lineTo(0, 3.3);
        g.draw(cube);
    }

    private static void diamond(Graphics2D g) {
        Path2D gem = new Path2D.Float();
        gem.moveTo(0, -3.4);
        gem.lineTo(3.2, 0);
        gem.lineTo(0, 3.4);
        gem.lineTo(-3.2, 0);
        gem.closePath();
        g.fill(gem);
    }

    private static void globe(Graphics2D g) {
        g.draw(new Ellipse2D.Float(-3.2f, -3.2f, 6.4f, 6.4f));
        g.draw(new Ellipse2D.Float(-1.3f, -3.2f, 2.6f, 6.4f));
        g.draw(new Line2D.Float(-3.2f, 0, 3.2f, 0));
    }

    private static void letter(Graphics2D g) {
        Path2D letter = new Path2D.Float();
        letter.moveTo(-3, 3);
        letter.lineTo(0, -3);
        letter.lineTo(3, 3);
        letter.moveTo(-1.5, 0.8);
        letter.lineTo(1.5, 0.8);
        g.draw(letter);
    }

    private static void sun(Graphics2D g) {
        g.fill(new Ellipse2D.Float(-1.6f, -1.6f, 3.2f, 3.2f));
        for (int i = 0; i < 8; i++) {
            double angle = i * Math.PI / 4;
            g.draw(new Line2D.Double(Math.cos(angle) * 2.5, Math.sin(angle) * 2.5,
                    Math.cos(angle) * 3.4, Math.sin(angle) * 3.4));
        }
    }

    private static void dots(Graphics2D g) {
        g.fill(new Ellipse2D.Float(-3.2f, 0.4f, 2.4f, 2.4f));
        g.fill(new Ellipse2D.Float(0.2f, 0.8f, 2.4f, 2.4f));
        g.fill(new Ellipse2D.Float(-1.4f, -3, 2.4f, 2.4f));
        g.fill(new Ellipse2D.Float(1.6f, -2, 1.6f, 1.6f));
    }
}
