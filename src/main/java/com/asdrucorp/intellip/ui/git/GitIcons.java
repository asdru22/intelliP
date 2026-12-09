package com.asdrucorp.intellip.ui.git;

import com.asdrucorp.intellip.git.GitChange;
import com.asdrucorp.intellip.ui.VectorIcon;
import com.formdev.flatlaf.ui.FlatUIUtils;

import javax.swing.Icon;
import java.awt.Color;
import java.awt.geom.Arc2D;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Line2D;
import java.awt.geom.Path2D;

/** Small vector icons for the Git tool window, in the JetBrains style. Colors follow the current theme. */
public final class GitIcons {

    private GitIcons() {
    }

    /** Two commits on a line and a third forking off: the branch widget. */
    static Icon branch() {
        return VectorIcon.of(g -> {
            g.draw(new Ellipse2D.Float(3, 1.5f, 3, 3));
            g.draw(new Ellipse2D.Float(3, 11.5f, 3, 3));
            g.draw(new Ellipse2D.Float(10, 4.5f, 3, 3));
            g.draw(new Line2D.Float(4.5f, 4.5f, 4.5f, 11.5f));
            Path2D fork = new Path2D.Float();
            fork.moveTo(11.5, 7.5);
            fork.curveTo(11.5, 10, 4.5, 8.5, 4.5, 11.5);
            g.draw(fork);
        });
    }

    static Icon refresh() {
        return VectorIcon.of(g -> {
            g.draw(new Arc2D.Float(2.5f, 2.5f, 11, 11, 90, 270, Arc2D.OPEN));
            Path2D head = new Path2D.Float();
            head.moveTo(6, 0.5);
            head.lineTo(8.2, 2.5);
            head.lineTo(6, 4.5);
            g.draw(head);
        });
    }

    /** An arrow down onto a line: pull (update project). */
    static Icon pull() {
        return arrow(true, true);
    }

    /** An arrow up from a line: push. */
    static Icon push() {
        return arrow(false, true);
    }

    /** An arrow down without a line: fetch. */
    static Icon fetch() {
        return arrow(true, false);
    }

    private static Icon arrow(boolean down, boolean line) {
        return VectorIcon.of(g -> {
            Color base = g.getColor();
            g.setColor(FlatUIUtils.getUIColor(down ? "Actions.Blue" : "Actions.Green", base));
            float from = down ? 2 : 13;
            float to = down ? 11 : 4;
            g.draw(new Line2D.Float(8, from, 8, to));
            Path2D head = new Path2D.Float();
            double barbs = down ? to - 3.5 : to + 3.5;
            head.moveTo(4.5, barbs);
            head.lineTo(8, to);
            head.lineTo(11.5, barbs);
            g.draw(head);
            if (line) {
                g.setColor(base);
                g.draw(new Line2D.Float(3, down ? 14 : 2, 13, down ? 14 : 2));
            }
        });
    }

    /** A price tag: releases. */
    static Icon tag() {
        return VectorIcon.of(g -> {
            Path2D tag = new Path2D.Float();
            tag.moveTo(2, 2);
            tag.lineTo(8, 2);
            tag.lineTo(14, 8);
            tag.lineTo(8, 14);
            tag.lineTo(2, 8);
            tag.closePath();
            g.draw(tag);
            g.fill(new Ellipse2D.Float(4.2f, 4.2f, 2.2f, 2.2f));
        });
    }

    static Icon diff() {
        return VectorIcon.of(g -> {
            Color base = g.getColor();
            g.setColor(FlatUIUtils.getUIColor("Actions.Green", base));
            g.draw(new Line2D.Float(3, 5, 9, 5));
            g.draw(new Line2D.Float(6, 2, 6, 8));
            g.setColor(FlatUIUtils.getUIColor("Actions.Red", base));
            g.draw(new Line2D.Float(7, 12, 13, 12));
        });
    }

    static Icon rollback() {
        return VectorIcon.of(g -> {
            Path2D path = new Path2D.Float();
            path.moveTo(3, 6);
            path.lineTo(10, 6);
            path.curveTo(14, 6, 14, 13, 10, 13);
            path.lineTo(6, 13);
            g.draw(path);
            Path2D head = new Path2D.Float();
            head.moveTo(6, 3);
            head.lineTo(3, 6);
            head.lineTo(6, 9);
            g.draw(head);
        });
    }

    static Icon hide() {
        return VectorIcon.of(g -> {
            g.draw(new Line2D.Float(3.5f, 8, 12.5f, 8));
        });
    }

    /**
     * The color JetBrains IDEs give the name of a file of {@code kind}, in the changes list and the project tree
     * (a folder holding changes is {@link GitChange.Kind#MODIFIED}).
     */
    public static Color changeColor(GitChange.Kind kind, boolean dark) {
        return switch (kind) {
            case MODIFIED, RENAMED -> dark ? new Color(0x6897BB) : new Color(0x0032A0);
            case ADDED -> dark ? new Color(0x629755) : new Color(0x067D17);
            case DELETED -> dark ? new Color(0x8C8C8C) : new Color(0x6C6C6C);
            case UNTRACKED -> dark ? new Color(0xD1675A) : new Color(0x993300);
            case CONFLICTED -> dark ? new Color(0xE05555) : new Color(0xD50000);
        };
    }
}
