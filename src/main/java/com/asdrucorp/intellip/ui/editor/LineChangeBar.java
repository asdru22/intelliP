package com.asdrucorp.intellip.ui.editor;

import com.asdrucorp.intellip.git.LineChange;
import com.formdev.flatlaf.util.UIScale;
import org.fife.ui.rtextarea.RTextArea;

import javax.swing.JComponent;
import javax.swing.ToolTipManager;
import javax.swing.text.BadLocationException;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.awt.event.MouseEvent;
import java.awt.geom.Path2D;
import java.util.List;

/**
 * The strip right of the line numbers that marks lines changed since the last commit, like JetBrains IDEs and VS Code:
 * a bar beside added and modified lines, a small triangle where lines were deleted. Paints what it is told; the
 * presenter works the changes out.
 */
final class LineChangeBar extends JComponent {

    private final RTextArea area;
    private List<LineChange> changes = List.of();
    private EditorTheme.ChangeColors colors;

    LineChangeBar(RTextArea area) {
        this.area = area;
        setOpaque(true);
        ToolTipManager.sharedInstance().registerComponent(this);
        // Wrapping and font changes move lines without any change of the marks.
        area.addComponentListener(new ComponentAdapter() {
            @Override
            public void componentResized(ComponentEvent e) {
                repaint();
            }
        });
    }

    void setChanges(List<LineChange> changes) {
        this.changes = List.copyOf(changes);
        repaint();
    }

    void setColors(EditorTheme.ChangeColors colors) {
        this.colors = colors;
        repaint();
    }

    @Override
    public Dimension getPreferredSize() {
        return new Dimension(UIScale.scale(8), 0);
    }

    @Override
    protected void paintComponent(Graphics graphics) {
        Graphics2D g = (Graphics2D) graphics.create();
        try {
            Rectangle clip = g.getClipBounds();
            g.setColor(getBackground());
            g.fillRect(clip.x, clip.y, clip.width, clip.height);
            if (colors == null) {
                return;
            }
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            int barX = UIScale.scale(2);
            int barWidth = UIScale.scale(4);
            for (LineChange change : changes) {
                Rectangle span = span(change);
                if (span == null || span.y > clip.y + clip.height || span.y + span.height < clip.y) {
                    continue;
                }
                if (change.kind() == LineChange.Kind.DELETED) {
                    int size = UIScale.scale(4);
                    Path2D triangle = new Path2D.Float();
                    triangle.moveTo(barX, span.y - size);
                    triangle.lineTo(barX + barWidth + UIScale.scale(1), span.y);
                    triangle.lineTo(barX, span.y + size);
                    triangle.closePath();
                    g.setColor(colors.deleted());
                    g.fill(triangle);
                } else {
                    g.setColor(change.kind() == LineChange.Kind.ADDED ? colors.added() : colors.modified());
                    g.fillRect(barX, span.y, barWidth, Math.max(1, span.height));
                }
            }
        } finally {
            g.dispose();
        }
    }

    @Override
    public String getToolTipText(MouseEvent event) {
        int slop = UIScale.scale(4);
        for (LineChange change : changes) {
            Rectangle span = span(change);
            if (span == null || event.getY() < span.y - slop || event.getY() > span.y + span.height + slop) {
                continue;
            }
            return switch (change.kind()) {
                case ADDED -> lines(change.count()) + " added";
                case MODIFIED -> lines(change.count()) + " modified";
                case DELETED -> "Lines deleted";
            };
        }
        return null;
    }

    private static String lines(int count) {
        return count == 1 ? "1 line" : count + " lines";
    }

    /**
     * Where {@code change}'s lines are, in the text area's coordinates (which this bar shares, as the scroll pane's
     * row header); a deleted block is the boundary between two lines (height 0). Null when it lies past the text,
     * which happens while marks wait to be worked out again after an edit.
     */
    private Rectangle span(LineChange change) {
        int lines = area.getLineCount();
        try {
            if (change.kind() == LineChange.Kind.DELETED) {
                int y = change.line() < lines ? area.yForLine(change.line()) : bottom(lines - 1);
                return y < 0 ? null : new Rectangle(0, y, getWidth(), 0);
            }
            if (change.line() >= lines) {
                return null;
            }
            int last = Math.min(lines - 1, change.line() + change.count() - 1);
            int top = area.yForLine(change.line());
            int bottom = last + 1 < lines ? area.yForLine(last + 1) : bottom(last);
            return top < 0 || bottom < 0 ? null : new Rectangle(0, top, getWidth(), bottom - top);
        } catch (BadLocationException e) {
            return null;
        }
    }

    /** The bottom of {@code line}, wrapped rows included. */
    private int bottom(int line) throws BadLocationException {
        int end = Math.max(area.getLineStartOffset(line), area.getLineEndOffset(line) - 1);
        Rectangle rect = area.modelToView2D(Math.min(end, area.getDocument().getLength())).getBounds();
        return rect.y + rect.height;
    }

    /** The color behind the marks: the gutter's. */
    @Override
    public void setBackground(Color background) {
        super.setBackground(background);
        repaint();
    }
}
