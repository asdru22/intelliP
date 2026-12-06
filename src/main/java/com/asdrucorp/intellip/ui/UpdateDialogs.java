package com.asdrucorp.intellip.ui;

import com.asdrucorp.intellip.presenter.UpdateView;

import javax.swing.BorderFactory;
import javax.swing.JCheckBoxMenuItem;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JMenuItem;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.util.function.BiConsumer;

/** The updater's view: its Help menu items, the update offer dialog and the status bar progress. */
final class UpdateDialogs implements UpdateView {

    private final Component owner;
    private final BiConsumer<String, Boolean> status;
    private final JMenuItem checkItem = new JMenuItem("Check for Updates…");
    private final JCheckBoxMenuItem startupItem = new JCheckBoxMenuItem("Check for Updates on Startup", true);
    private Listener listener;

    /** @param status shows a message in the status bar, with or without the progress indicator */
    UpdateDialogs(Component owner, BiConsumer<String, Boolean> status) {
        this.owner = owner;
        this.status = status;
        checkItem.addActionListener(_ -> {
            if (listener != null) {
                listener.onCheckForUpdatesRequested();
            }
        });
        startupItem.addActionListener(_ -> {
            if (listener != null) {
                listener.onCheckOnStartupChanged(startupItem.isSelected());
            }
        });
    }

    JMenuItem checkItem() {
        return checkItem;
    }

    JMenuItem startupItem() {
        return startupItem;
    }

    @Override
    public void setListener(Listener listener) {
        this.listener = listener;
    }

    @Override
    public void setCheckOnStartup(boolean check) {
        startupItem.setSelected(check);
    }

    @Override
    public Choice askUpdate(Offer offer) {
        JPanel panel = new JPanel(new BorderLayout(0, 8));
        panel.add(new JLabel("<html><b>intelliP " + offer.latest() + " is available</b> (you have " + offer.current()
                + ").<br>Update downloads the installer, closes intelliP and starts the installer.</html>"),
                BorderLayout.NORTH);
        if (!offer.notes().isBlank()) {
            JTextArea notes = new JTextArea(offer.notes());
            notes.setEditable(false);
            notes.setLineWrap(true);
            notes.setWrapStyleWord(true);
            notes.setBorder(BorderFactory.createEmptyBorder(4, 6, 4, 6));
            JScrollPane scroll = new JScrollPane(notes);
            scroll.setPreferredSize(new Dimension(460, 180));
            JPanel box = new JPanel(new BorderLayout(0, 4));
            box.add(new JLabel(offer.title()), BorderLayout.NORTH);
            box.add(scroll, BorderLayout.CENTER);
            panel.add(box, BorderLayout.CENTER);
        }
        Object[] options = {"Update", "Later", "Skip This Version"};
        int answer = JOptionPane.showOptionDialog(owner, panel, "Update Available", JOptionPane.DEFAULT_OPTION,
                JOptionPane.INFORMATION_MESSAGE, null, options, options[0]);
        return switch (answer) {
            case 0 -> Choice.UPDATE;
            case 2 -> Choice.SKIP;
            default -> Choice.LATER;
        };
    }

    @Override
    public void showMessage(String title, String message) {
        JComponent text = new JLabel("<html>" + escape(message).replace("\n", "<br>") + "</html>");
        JOptionPane.showMessageDialog(owner, text, title, JOptionPane.INFORMATION_MESSAGE);
    }

    @Override
    public void setStatus(String message, boolean busy) {
        status.accept(message, busy);
    }

    private static String escape(String text) {
        return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }
}
