package com.asdrucorp.intellip.ui.editor;

import com.asdrucorp.intellip.language.LanguageSupport;
import com.asdrucorp.intellip.presenter.EditorView;
import com.asdrucorp.intellip.presenter.Theme;
import org.fife.ui.rsyntaxtextarea.RSyntaxDocument;
import org.fife.ui.rsyntaxtextarea.RSyntaxTextArea;
import org.fife.ui.rtextarea.RTextScrollPane;

import javax.swing.AbstractAction;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTextField;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.Window;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.util.Optional;
import java.util.function.Function;

/**
 * The Extract Function dialog: name and folder of the new function, and the commands it gets (highlighted like the
 * editor, editable). Every edit is checked by the presenter's function; the line below the fields shows the file it
 * creates or what is wrong, and Extract is enabled only without a problem. Enter extracts (Ctrl+Enter in the commands),
 * Escape cancels. Opens next to the caret.
 */
final class ExtractFunctionDialog extends JDialog {

    private final JTextField name = new JTextField(24);
    private final JTextField folder = new JTextField(24);
    private final RSyntaxTextArea commands = new RSyntaxTextArea(8, 60);
    private final JLabel status = new JLabel(" ");
    private final JButton extract = new JButton("Extract");
    private final Function<EditorView.Extraction, EditorView.ExtractionCheck> check;
    private EditorView.Extraction result;

    private ExtractFunctionDialog(Window owner, EditorView.Extraction proposal,
                                  Function<EditorView.Extraction, EditorView.ExtractionCheck> check,
                                  LanguageSupport language, Theme theme) {
        super(owner, "Extract Function", ModalityType.APPLICATION_MODAL);
        this.check = check;
        name.setText(proposal.name());
        folder.setText(proposal.folder());

        McFunctionTokenMaker tokenMaker = new McFunctionTokenMaker();
        if (language != null) {
            tokenMaker.setLanguageSupport(language);
        }
        ((RSyntaxDocument) commands.getDocument()).setSyntaxStyle(tokenMaker);
        commands.setCodeFoldingEnabled(false);
        commands.setAntiAliasingEnabled(true);
        commands.setTabsEmulated(true);
        commands.setTabSize(4);
        commands.setHighlightCurrentLine(false);
        commands.setText(proposal.commands());
        commands.setCaretPosition(0);
        commands.discardAllEdits();
        RTextScrollPane scroll = new RTextScrollPane(commands, true);
        if (theme != null) {
            EditorTheme.apply(theme, commands, scroll.getGutter());
        }

        JPanel fields = new JPanel(new GridBagLayout());
        GridBagConstraints c = new GridBagConstraints();
        c.insets = new Insets(4, 0, 4, 8);
        c.anchor = GridBagConstraints.WEST;
        addRow(fields, c, 0, "Name:", name);
        addRow(fields, c, 1, "Folder:", folder);
        c.gridx = 0;
        c.gridy = 2;
        c.gridwidth = 2;
        c.weightx = 1;
        c.fill = GridBagConstraints.HORIZONTAL;
        fields.add(new JLabel("Commands:"), c);
        c.gridy = 3;
        c.weighty = 1;
        c.fill = GridBagConstraints.BOTH;
        scroll.setPreferredSize(new Dimension(560, 200));
        fields.add(scroll, c);
        c.gridy = 4;
        c.weighty = 0;
        c.fill = GridBagConstraints.HORIZONTAL;
        fields.add(status, c);

        JButton cancel = new JButton("Cancel");
        cancel.addActionListener(_ -> dispose());
        extract.addActionListener(_ -> confirm());
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        buttons.add(extract);
        buttons.add(cancel);

        JPanel content = new JPanel(new BorderLayout(0, 8));
        content.setBorder(BorderFactory.createEmptyBorder(12, 12, 12, 12));
        content.add(fields, BorderLayout.CENTER);
        content.add(buttons, BorderLayout.SOUTH);
        setContentPane(content);
        getRootPane().setDefaultButton(extract);

        content.registerKeyboardAction(_ -> dispose(), KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0),
                JComponent.WHEN_IN_FOCUSED_WINDOW);
        String confirmKey = "intellip-extract-confirm";
        commands.getInputMap().put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, KeyEvent.CTRL_DOWN_MASK), confirmKey);
        commands.getActionMap().put(confirmKey, new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                confirm();
            }
        });

        DocumentListener recheck = new DocumentListener() {
            @Override
            public void insertUpdate(DocumentEvent e) {
                recheck();
            }

            @Override
            public void removeUpdate(DocumentEvent e) {
                recheck();
            }

            @Override
            public void changedUpdate(DocumentEvent e) {
            }
        };
        name.getDocument().addDocumentListener(recheck);
        folder.getDocument().addDocumentListener(recheck);
        commands.getDocument().addDocumentListener(recheck);
        recheck();
        pack();
        setMinimumSize(getSize());
    }

    private static void addRow(JPanel panel, GridBagConstraints c, int row, String label, JComponent field) {
        c.gridx = 0;
        c.gridy = row;
        c.gridwidth = 1;
        c.weightx = 0;
        c.fill = GridBagConstraints.NONE;
        panel.add(new JLabel(label), c);
        c.gridx = 1;
        c.weightx = 1;
        c.fill = GridBagConstraints.HORIZONTAL;
        panel.add(field, c);
    }

    private EditorView.Extraction current() {
        return new EditorView.Extraction(folder.getText(), name.getText(), commands.getText());
    }

    private void recheck() {
        EditorView.ExtractionCheck answer = check.apply(current());
        boolean ok = answer.problem() == null;
        extract.setEnabled(ok);
        if (ok) {
            status.setForeground(UIManager.getColor("Label.disabledForeground"));
            status.setText("Creates " + answer.file());
        } else {
            Color error = UIManager.getColor("Component.error.focusedBorderColor");
            status.setForeground(error != null ? error : Color.RED);
            status.setText(answer.problem());
        }
    }

    private void confirm() {
        if (!extract.isEnabled()) {
            return;
        }
        result = current();
        dispose();
    }

    /**
     * Shows the dialog next to {@code anchor} (screen position of the caret, or null to center on {@code parent}) and
     * waits for the answer.
     */
    static Optional<EditorView.Extraction> ask(Component parent, Point anchor, EditorView.Extraction proposal,
                                               Function<EditorView.Extraction, EditorView.ExtractionCheck> check,
                                               LanguageSupport language, Theme theme) {
        Window owner = parent == null ? null : SwingUtilities.getWindowAncestor(parent);
        ExtractFunctionDialog dialog = new ExtractFunctionDialog(owner, proposal, check, language, theme);
        if (anchor == null) {
            dialog.setLocationRelativeTo(parent);
        } else {
            Rectangle screen = owner != null ? owner.getGraphicsConfiguration().getBounds()
                    : dialog.getGraphicsConfiguration().getBounds();
            int x = Math.clamp(anchor.x, screen.x, Math.max(screen.x, screen.x + screen.width - dialog.getWidth()));
            int y = Math.clamp(anchor.y, screen.y, Math.max(screen.y, screen.y + screen.height - dialog.getHeight()));
            dialog.setLocation(x, y);
        }
        dialog.name.selectAll();
        dialog.addWindowListener(new WindowAdapter() {
            @Override
            public void windowOpened(WindowEvent e) {
                dialog.name.requestFocusInWindow();
            }
        });
        dialog.setVisible(true);
        return Optional.ofNullable(dialog.result);
    }
}
