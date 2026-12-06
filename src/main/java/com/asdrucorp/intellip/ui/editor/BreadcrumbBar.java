package com.asdrucorp.intellip.ui.editor;

import com.asdrucorp.intellip.language.Breadcrumb;
import com.asdrucorp.intellip.presenter.Theme;

import javax.swing.BorderFactory;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.UIManager;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.FlowLayout;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.List;
import java.util.function.Consumer;

/**
 * The strip under the editor showing where the caret is in the document's structure ({@code pools[0] › entries[2] item
 * › name}), like JetBrains' breadcrumbs. Each step is clickable; the click goes to {@code onClick}. Hidden while there
 * is no path (functions, plain text, the top level of a JSON file).
 */
final class BreadcrumbBar extends JPanel {

    private static final String SEPARATOR = " › ";

    private final Consumer<Breadcrumb> onClick;
    private List<Breadcrumb> shown = List.of();
    private Color foreground = UIManager.getColor("Label.foreground");
    private Color dim = UIManager.getColor("Label.disabledForeground");
    private Color hover = UIManager.getColor("Component.accentColor");

    BreadcrumbBar(Consumer<Breadcrumb> onClick) {
        super(new FlowLayout(FlowLayout.LEFT, 0, 3));
        this.onClick = onClick;
        setVisible(false);
    }

    void setPath(List<Breadcrumb> path) {
        if (path.equals(shown)) {
            return;
        }
        shown = List.copyOf(path);
        removeAll();
        for (int i = 0; i < shown.size(); i++) {
            if (i > 0) {
                add(plain(SEPARATOR, dim));
            }
            add(step(shown.get(i)));
        }
        setVisible(!shown.isEmpty());
        revalidate();
        repaint();
    }

    void applyTheme(Theme theme) {
        setBackground(EditorTheme.background(theme));
        Color line = UIManager.getColor("Component.borderColor");
        setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(1, 0, 0, 0, line == null ? EditorTheme.dimForeground(theme) : line),
                BorderFactory.createEmptyBorder(0, 8, 0, 8)));
        foreground = UIManager.getColor("Label.foreground");
        dim = EditorTheme.dimForeground(theme);
        Color accent = UIManager.getColor("Component.accentColor");
        hover = accent == null ? foreground : accent;
        List<Breadcrumb> path = shown;
        shown = List.of();
        setPath(path);
    }

    private JLabel step(Breadcrumb crumb) {
        JLabel label = plain(text(crumb, foreground), foreground);
        label.setToolTipText(crumb.detail() == null ? null : crumb.label() + " (" + crumb.detail() + ")");
        label.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        label.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseEntered(MouseEvent e) {
                label.setText(text(crumb, hover));
            }

            @Override
            public void mouseExited(MouseEvent e) {
                label.setText(text(crumb, foreground));
            }

            @Override
            public void mouseClicked(MouseEvent e) {
                onClick.accept(crumb);
            }
        });
        return label;
    }

    /** The step's name in {@code color}, what the object there is dimmed after it. */
    private String text(Breadcrumb crumb, Color color) {
        StringBuilder html = new StringBuilder("<html><span style='color:").append(hex(color)).append("'>")
                .append(escape(crumb.label())).append("</span>");
        if (crumb.detail() != null) {
            html.append(" <span style='color:").append(hex(dim)).append("'>").append(escape(crumb.detail()))
                    .append("</span>");
        }
        return html.append("</html>").toString();
    }

    private JLabel plain(String text, Color color) {
        JLabel label = new JLabel(text);
        label.setForeground(color);
        return label;
    }

    private static String hex(Color color) {
        return color == null ? "inherit" : String.format("#%06X", color.getRGB() & 0xFFFFFF);
    }

    private static String escape(String text) {
        return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }
}
