package com.asdrucorp.intellip.ui.editor;

import com.asdrucorp.intellip.git.LineChange;
import com.asdrucorp.intellip.language.Breadcrumb;
import com.asdrucorp.intellip.language.Diagnostic;
import com.asdrucorp.intellip.language.DocumentLink;
import com.asdrucorp.intellip.language.LanguageSupport;
import com.asdrucorp.intellip.presenter.EditorView;
import com.asdrucorp.intellip.presenter.Theme;
import com.asdrucorp.intellip.settings.KeyAction;
import com.asdrucorp.intellip.ui.KeyBindings;
import org.fife.ui.autocomplete.AutoCompletion;
import org.fife.ui.autocomplete.DescWindowVisibility;
import org.fife.ui.rsyntaxtextarea.ErrorStrip;
import org.fife.ui.rsyntaxtextarea.LinkGeneratorResult;
import org.fife.ui.rsyntaxtextarea.RSyntaxDocument;
import org.fife.ui.rsyntaxtextarea.RSyntaxTextArea;
import org.fife.ui.rsyntaxtextarea.RSyntaxUtilities;
import org.fife.ui.rsyntaxtextarea.folding.Fold;
import org.fife.ui.rsyntaxtextarea.folding.FoldManager;
import org.fife.ui.rtextarea.ExpandedFoldRenderStrategy;
import org.fife.ui.rtextarea.FoldIndicatorStyle;
import org.fife.ui.rtextarea.RTextScrollPane;

import javax.swing.AbstractAction;
import javax.swing.Action;
import javax.swing.BorderFactory;
import javax.swing.JComponent;
import javax.swing.JMenuItem;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.event.HyperlinkEvent;
import javax.swing.event.PopupMenuEvent;
import javax.swing.event.PopupMenuListener;
import javax.swing.text.BadLocationException;
import javax.swing.text.Highlighter;
import javax.swing.text.JTextComponent;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.Shape;
import java.awt.event.ActionEvent;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.awt.event.KeyEvent;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;

/**
 * The code editor view: RSyntaxTextArea with a token maker and completion popup driven by the language support the
 * presenter picks for the open file (functions, JSON, plain text), squiggles, and an error strip. Passive: it renders what the presenter pushes and reports edits, caret moves and link clicks.
 * Ctrl+hover underlines the links the language support reports; the click goes to the presenter, which opens the target.
 * One per editor tab, created by {@link EditorTabsPanel}.
 */
public final class EditorPanel extends JPanel implements EditorView {

    private final RSyntaxTextArea area = new RSyntaxTextArea(30, 100);
    private final RTextScrollPane scrollPane;
    private final McFunctionTokenMaker tokenMaker = new McFunctionTokenMaker();
    private final McFunctionCompletionProvider completions = new McFunctionCompletionProvider();
    private final DiagnosticsParser diagnostics = new DiagnosticsParser();
    private final AutoCompletion autoCompletion;
    private final FindBar findBar = new FindBar(area);
    private final LineChangeBar changeBar = new LineChangeBar(area);
    private final BreadcrumbBar breadcrumbs = new BreadcrumbBar(this::goToCrumb);
    private LanguageSupport languageSupport;
    private Theme theme;
    private Object hintTag;

    private Listener listener = new Listener() {
        @Override
        public void onTextChanged(String text) {
        }

        @Override
        public void onCaretMoved(int line, int column) {
        }

        @Override
        public void onLinkActivated(DocumentLink link) {
        }

        @Override
        public boolean onTabPressed(String text, int caret) {
            return false;
        }
    };

    public EditorPanel() {
        super(new BorderLayout());
        LanguageFoldParser.install(area);
        ((RSyntaxDocument) area.getDocument()).setSyntaxStyle(tokenMaker);
        area.setAntiAliasingEnabled(true);
        area.setHighlightCurrentLine(true);
        area.setBracketMatchingEnabled(true);
        area.setAnimateBracketMatching(false);
        area.setPaintMatchedBracketPair(true);
        area.setMarkOccurrences(false);
        area.setTabSize(4);
        area.setBorder(BorderFactory.createEmptyBorder(0, 6, 0, 0));
        area.addParser(diagnostics);

        area.setTabsEmulated(true);
        autoCompletion = new AutoCompletion(completions) {
            {
                // A space after a completed word (empty prefix) must refresh the popup, not close it: the library
                // would otherwise hide it and show nothing until the first letter of the next word.
                setHideOnNoText(false);
            }
        };
        autoCompletion.setAutoActivationEnabled(true);
        autoCompletion.setAutoActivationDelay(120);
        autoCompletion.setAutoCompleteSingleChoices(false);
        autoCompletion.setDescWindowVisibility(DescWindowVisibility.NEVER);
        autoCompletion.setListCellRenderer(new CompletionCellRenderer());
        autoCompletion.setChoicesWindowSize(460, 260);
        autoCompletion.install(area);

        scrollPane = new RTextScrollPane(area, true);
        scrollPane.setBorder(BorderFactory.createEmptyBorder());
        scrollPane.getGutter().setFoldIndicatorStyle(FoldIndicatorStyle.MODERN);
        scrollPane.getGutter().setExpandedFoldRenderStrategy(ExpandedFoldRenderStrategy.ON_HOVER);
        // The change marks go between the line numbers and the text. The scroll pane keeps a row header that is not
        // its gutter as it is (it only swaps the gutter in or out when the gutter's own parts are switched).
        JPanel rowHeader = new JPanel(new BorderLayout());
        rowHeader.add(scrollPane.getGutter(), BorderLayout.CENTER);
        rowHeader.add(changeBar, BorderLayout.EAST);
        scrollPane.setRowHeaderView(rowHeader);
        add(scrollPane, BorderLayout.CENTER);
        add(new ErrorStrip(area), BorderLayout.EAST);
        add(findBar, BorderLayout.NORTH);
        add(breadcrumbs, BorderLayout.SOUTH);
        installFindKeys();
        installFoldKeys();

        area.getDocument().addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(DocumentEvent e) {
                diagnostics.edited(e.getOffset(), e.getLength());
                // Rebuild the squiggles from the shifted list now: highlights RSyntaxTextArea already installed
                // follow the text on their own, and one whose text was deleted collapses to nothing, which the
                // wrapped view paints along the bottom of the whole editor until the next reparse.
                area.forceReparsing(diagnostics);
                listener.onTextChanged(area.getText());
                completeAfterPair(e);
            }

            @Override
            public void removeUpdate(DocumentEvent e) {
                diagnostics.edited(e.getOffset(), -e.getLength());
                area.forceReparsing(diagnostics);
                listener.onTextChanged(area.getText());
            }

            @Override
            public void changedUpdate(DocumentEvent e) {
            }
        });
        area.setLinkGenerator((textArea, offset) -> languageSupport == null ? null
                : languageSupport.linkAt(textArea.getText(), offset).map(this::linkResult).orElse(null));
        interceptTab();
        edgeCaretMoves();
        installExtractFunction();
        installReformat();
        area.addCaretListener(_ -> listener.onCaretMoved(area.getCaretLineNumber() + 1,
                area.getCaretOffsetFromLineStart() + 1));
    }

    /** Ctrl+F finds, Ctrl+R finds and replaces, F3 / Shift+F3 step through the matches (keys from the keymap). */
    private void installFindKeys() {
        KeyBindings.bind(area, JComponent.WHEN_FOCUSED, KeyAction.FIND, () -> findBar.open(false));
        KeyBindings.bind(area, JComponent.WHEN_FOCUSED, KeyAction.REPLACE, () -> findBar.open(true));
        KeyBindings.bind(area, JComponent.WHEN_FOCUSED, KeyAction.FIND_NEXT, () -> findBar.step(true));
        KeyBindings.bind(area, JComponent.WHEN_FOCUSED, KeyAction.FIND_PREVIOUS, () -> findBar.step(false));
        bindKey("find-close", KeyEvent.VK_ESCAPE, 0, findBar::close);
    }

    /** Collapse / Expand the block at the caret, Collapse All / Expand All (keys from the keymap). */
    private void installFoldKeys() {
        KeyBindings.bind(area, JComponent.WHEN_FOCUSED, KeyAction.COLLAPSE_FOLD, () -> {
            Fold fold = area.getFoldManager().getDeepestOpenFoldContaining(area.getCaretPosition());
            if (fold != null) {
                // The caret would be hidden inside: it goes to the line that stays, like JetBrains.
                area.setCaretPosition(fold.getStartOffset());
                fold.setCollapsed(true);
                RSyntaxUtilities.possiblyRepaintGutter(area);
            }
        });
        KeyBindings.bind(area, JComponent.WHEN_FOCUSED, KeyAction.EXPAND_FOLD, () -> {
            Fold fold = area.getFoldManager().getFoldForLine(area.getCaretLineNumber());
            if (fold != null && fold.isCollapsed()) {
                fold.setCollapsed(false);
                RSyntaxUtilities.possiblyRepaintGutter(area);
            }
        });
        KeyBindings.bind(area, JComponent.WHEN_FOCUSED, KeyAction.COLLAPSE_ALL_FOLDS, () -> collapseAll(true));
        KeyBindings.bind(area, JComponent.WHEN_FOCUSED, KeyAction.EXPAND_ALL_FOLDS, () -> collapseAll(false));
    }

    private void collapseAll(boolean collapsed) {
        FoldManager folds = area.getFoldManager();
        for (int i = 0; i < folds.getFoldCount(); i++) {
            setCollapsed(folds.getFold(i), collapsed);
        }
        // The caret may sit in a line that is now hidden.
        folds.ensureOffsetNotInClosedFold(area.getCaretPosition());
        RSyntaxUtilities.possiblyRepaintGutter(area);
        area.repaint();
    }

    private static void setCollapsed(Fold fold, boolean collapsed) {
        for (int i = 0; i < fold.getChildCount(); i++) {
            setCollapsed(fold.getChild(i), collapsed);
        }
        fold.setCollapsed(collapsed);
    }

    /** Opens any collapsed block hiding {@code offset}, so the caret put there can be seen. */
    private void reveal(int offset) {
        if (area.getFoldManager().ensureOffsetNotInClosedFold(offset)) {
            RSyntaxUtilities.possiblyRepaintGutter(area);
        }
    }

    /**
     * Refactor → Extract Function… at the end of the editor's context menu, and its shortcut: greyed out where the
     * presenter says it does not apply (not a function file).
     */
    private void installExtractFunction() {
        JMenuItem item = new JMenuItem("Extract Function…");
        item.addActionListener(_ -> extractFunction());
        JPopupMenu menu = area.getPopupMenu();
        if (menu != null) {
            menu.addSeparator();
            menu.add(item);
            menu.addPopupMenuListener(new PopupMenuListener() {
                @Override
                public void popupMenuWillBecomeVisible(PopupMenuEvent e) {
                    item.setEnabled(area.isEditable() && listener.canExtractFunction());
                    item.setAccelerator(KeyBindings.stroke(KeyAction.EXTRACT_FUNCTION));
                }

                @Override
                public void popupMenuWillBecomeInvisible(PopupMenuEvent e) {
                }

                @Override
                public void popupMenuCanceled(PopupMenuEvent e) {
                }
            });
        }
        KeyBindings.bind(area, JComponent.WHEN_FOCUSED, KeyAction.EXTRACT_FUNCTION, this::extractFunction);
    }

    /** Reformat File in the editor's context menu, and its shortcut: greyed out where it does not apply (not JSON). */
    private void installReformat() {
        JMenuItem item = new JMenuItem("Reformat File");
        item.addActionListener(_ -> reformat());
        JPopupMenu menu = area.getPopupMenu();
        if (menu != null) {
            menu.add(item);
            menu.addPopupMenuListener(new PopupMenuListener() {
                @Override
                public void popupMenuWillBecomeVisible(PopupMenuEvent e) {
                    item.setEnabled(area.isEditable() && listener.canReformat());
                    item.setAccelerator(KeyBindings.stroke(KeyAction.REFORMAT));
                }

                @Override
                public void popupMenuWillBecomeInvisible(PopupMenuEvent e) {
                }

                @Override
                public void popupMenuCanceled(PopupMenuEvent e) {
                }
            });
        }
        KeyBindings.bind(area, JComponent.WHEN_FOCUSED, KeyAction.REFORMAT, this::reformat);
    }

    private void reformat() {
        if (area.isEditable() && listener.canReformat()) {
            listener.onReformat();
        }
    }

    private void extractFunction() {
        if (area.isEditable() && listener.canExtractFunction()) {
            listener.onExtractFunction(area.getSelectionStart(), area.getSelectionEnd());
        }
    }

    @Override
    public Optional<Extraction> askExtraction(Extraction proposal, Function<Extraction, ExtractionCheck> check) {
        Point anchor = null;
        try {
            Rectangle caret = area.modelToView2D(area.getSelectionStart()).getBounds();
            anchor = new Point(caret.x, caret.y + caret.height + 4);
            SwingUtilities.convertPointToScreen(anchor, area);
        } catch (BadLocationException | RuntimeException e) {
            anchor = null;
        }
        Optional<Extraction> answer = ExtractFunctionDialog.ask(this, anchor, proposal, check, languageSupport, theme);
        area.requestFocusInWindow();
        return answer;
    }

    private void bindKey(String name, int key, int modifiers, Runnable action) {
        String id = "intellip-" + name;
        area.getInputMap().put(KeyStroke.getKeyStroke(key, modifiers), id);
        area.getActionMap().put(id, new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                action.run();
            }
        });
    }

    /**
     * Up on the first line goes to the start of the document, Down on the last to its end, like JetBrains. The stock
     * action leaves the caret where it is there; when it did not move, the caret goes to the edge instead (selecting
     * up to it for the Shift variants). Works with soft wrap too, as "first line" is then the first visual row.
     */
    private void edgeCaretMoves() {
        edgeMove("caret-up", false, false);
        edgeMove("selection-up", true, false);
        edgeMove("caret-down", false, true);
        edgeMove("selection-down", true, true);
    }

    private void edgeMove(String name, boolean select, boolean down) {
        Action original = area.getActionMap().get(name);
        if (original == null) {
            return;
        }
        area.getActionMap().put(name, new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                int before = area.getCaret().getDot();
                original.actionPerformed(e);
                if (area.getCaret().getDot() != before) {
                    return;
                }
                int edge = down ? area.getDocument().getLength() : 0;
                if (select) {
                    area.getCaret().moveDot(edge);
                } else {
                    area.setCaretPosition(edge);
                }
            }
        });
    }

    /** Tab goes to the presenter first (Tab shortcuts); when it declines, the editor's own Tab action runs. */
    private void interceptTab() {
        KeyStroke tab = KeyStroke.getKeyStroke(KeyEvent.VK_TAB, 0);
        Object name = area.getInputMap().get(tab);
        Action original = name == null ? null : area.getActionMap().get(name);
        Object key = name == null ? "intellip-tab" : name;
        area.getInputMap().put(tab, key);
        area.getActionMap().put(key, new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                boolean handled = area.getSelectionStart() == area.getSelectionEnd()
                        && listener.onTabPressed(area.getText(), area.getCaretPosition());
                if (!handled && original != null) {
                    original.actionPerformed(e);
                }
            }
        });
    }

    /**
     * Typing {@code "} or {@code [} also inserts the closing character and puts the caret back between the two. That
     * caret move cancels the completion library's own auto-popup, so when the closing half of such a pair arrives,
     * completion opens here once the caret has settled between them, like typing the opening character alone would
     * (no popup, and no beep, when there is nothing to suggest).
     */
    private void completeAfterPair(DocumentEvent e) {
        int closing = e.getOffset();
        if (e.getLength() != 1 || closing == 0) {
            return;
        }
        try {
            String pair = area.getDocument().getText(closing - 1, 2);
            if (!pair.equals("\"\"") && !pair.equals("[]")) {
                return;
            }
        } catch (BadLocationException ex) {
            return;
        }
        SwingUtilities.invokeLater(() -> {
            if (area.getCaretPosition() == closing && !completions.getCompletions(area).isEmpty()) {
                autoCompletion.doCompletion();
            }
        });
    }

    /** RSyntaxTextArea underlines the token that starts at the result's source offset. */
    private LinkGeneratorResult linkResult(DocumentLink link) {
        return new LinkGeneratorResult() {
            @Override
            public HyperlinkEvent execute() {
                listener.onLinkActivated(link);
                return null;
            }

            @Override
            public int getSourceOffset() {
                return link.start();
            }
        };
    }

    /** A click on a breadcrumb: the caret goes to the start of that step, scrolled into view, focus back in the text. */
    private void goToCrumb(Breadcrumb crumb) {
        setCaret(crumb.start());
        area.requestFocusInWindow();
    }

    @Override
    public void setListener(Listener listener) {
        this.listener = listener;
    }

    @Override
    public void setText(String text) {
        area.setText(text);
        area.setCaretPosition(0);
        area.discardAllEdits();
    }

    @Override
    public void replaceRange(int start, int end, String replacement) {
        int length = area.getDocument().getLength();
        area.beginAtomicEdit();
        try {
            area.replaceRange(replacement, Math.clamp(start, 0, length), Math.clamp(end, 0, length));
        } finally {
            area.endAtomicEdit();
        }
    }

    @Override
    public void showHint(Hint hint) {
        if (hintTag != null) {
            area.getHighlighter().removeHighlight(hintTag);
            hintTag = null;
        }
        if (hint != null && hint.start() < hint.end() && hint.end() <= area.getDocument().getLength()) {
            try {
                hintTag = area.getHighlighter().addHighlight(hint.start(), hint.end(), new HintPainter(hint));
            } catch (BadLocationException e) {
                hintTag = null;
            }
        }
        area.repaint();
    }

    /**
     * Draws the word a Tab press would replace as a dimmed italic suggestion, with a small label above it (below on the
     * first visible row) saying what Tab does.
     */
    private final class HintPainter implements Highlighter.HighlightPainter {
        private final Hint hint;

        HintPainter(Hint hint) {
            this.hint = hint;
        }

        @Override
        public void paint(Graphics g, int p0, int p1, Shape bounds, JTextComponent c) {
            try {
                Rectangle from = area.modelToView2D(p0).getBounds();
                Rectangle to = area.modelToView2D(p1).getBounds();
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
                if (hint.ghost()) {
                    g2.setColor(area.getBackground());
                    g2.fillRect(from.x, from.y, to.x - from.x, from.height);
                    g2.setFont(area.getFont().deriveFont(Font.ITALIC));
                    g2.setColor(withAlpha(area.getForeground(), 120));
                    g2.drawString(area.getText(p0, p1 - p0), from.x, from.y + g2.getFontMetrics().getAscent());
                }
                Font small = area.getFont().deriveFont(Font.PLAIN, Math.max(10f, area.getFont().getSize2D() - 2f));
                g2.setFont(small);
                FontMetrics metrics = g2.getFontMetrics();
                int width = metrics.stringWidth(hint.message()) + 12;
                int height = metrics.getHeight() + 4;
                int y = from.y - height - 2 >= area.getVisibleRect().y ? from.y - height - 2 : from.y + from.height + 2;
                g2.setColor(area.getCurrentLineHighlightColor());
                g2.fillRoundRect(from.x, y, width, height, 6, 6);
                g2.setColor(withAlpha(area.getForeground(), 90));
                g2.drawRoundRect(from.x, y, width, height, 6, 6);
                g2.setColor(area.getForeground());
                g2.drawString(hint.message(), from.x + 6, y + 2 + metrics.getAscent());
                g2.dispose();
            } catch (BadLocationException e) {
                // The text changed under the hint; the presenter replaces it with the caret move that follows.
            }
        }
    }

    private static Color withAlpha(Color color, int alpha) {
        return new Color(color.getRed(), color.getGreen(), color.getBlue(), alpha);
    }

    @Override
    public void setCaret(int offset) {
        int caret = Math.clamp(offset, 0, area.getDocument().getLength());
        reveal(caret);
        area.setCaretPosition(caret);
    }

    @Override
    public void select(int start, int end) {
        int length = area.getDocument().getLength();
        reveal(Math.clamp(start, 0, length));
        reveal(Math.clamp(end, 0, length));
        area.setCaretPosition(Math.clamp(start, 0, length));
        area.moveCaretPosition(Math.clamp(end, 0, length));
        area.requestFocusInWindow();
    }

    @Override
    public void setLanguageSupport(LanguageSupport languageSupport) {
        this.languageSupport = languageSupport;
        tokenMaker.setLanguageSupport(languageSupport);
        completions.setLanguageSupport(languageSupport);
        // JSON indents its blocks by two spaces, like the vanilla files.
        area.setTabSize(languageSupport.indentsBlocks() ? 2 : 4);
        // Re-installing the token maker makes the document drop cached line state and re-highlight.
        ((RSyntaxDocument) area.getDocument()).setSyntaxStyle(tokenMaker);
        LanguageFoldParser.setLanguage(area, languageSupport);
        area.repaint();
    }

    @Override
    public void showDiagnostics(List<Diagnostic> problems) {
        diagnostics.setDiagnostics(problems);
        area.forceReparsing(diagnostics);
    }

    @Override
    public void showBreadcrumbs(List<Breadcrumb> path) {
        breadcrumbs.setPath(path);
    }

    @Override
    public void showLineChanges(List<LineChange> changes) {
        changeBar.setChanges(changes);
    }

    @Override
    public void goToLine(int line) {
        try {
            int offset = area.getLineStartOffset(Math.clamp(line - 1, 0, Math.max(0, area.getLineCount() - 1)));
            reveal(offset);
            area.setCaretPosition(offset);
            // Center the line, like JetBrains' navigation does.
            Rectangle target = area.modelToView2D(offset).getBounds();
            Rectangle visible = area.getVisibleRect();
            target.y = Math.max(0, target.y - (visible.height - target.height) / 2);
            target.height = visible.height;
            area.scrollRectToVisible(target);
        } catch (BadLocationException e) {
            area.setCaretPosition(0);
        }
    }

    @Override
    public void setWordWrap(boolean wordWrap) {
        area.setLineWrap(wordWrap);
        area.setWrapStyleWord(true);
    }

    @Override
    public void setReadOnly(boolean readOnly) {
        area.setEditable(!readOnly);
        if (readOnly && !Boolean.TRUE.equals(area.getClientProperty(READ_ONLY_CARET))) {
            area.putClientProperty(READ_ONLY_CARET, true);
            // Swing hides the caret of a text component that is not editable; JetBrains shows it in read-only files.
            area.addFocusListener(new FocusAdapter() {
                @Override
                public void focusGained(FocusEvent e) {
                    if (!area.isEditable()) {
                        area.getCaret().setVisible(true);
                    }
                }
            });
        }
    }

    private static final String READ_ONLY_CARET = "intellip.readOnlyCaret";

    @Override
    public void applyTheme(Theme theme) {
        this.theme = theme;
        EditorTheme.apply(theme, area, scrollPane.getGutter());
        changeBar.setBackground(EditorTheme.gutterBackground(theme));
        breadcrumbs.applyTheme(theme);
        changeBar.setColors(EditorTheme.changeColors(theme));
        diagnostics.setColor(EditorTheme.errorColor(theme));
        diagnostics.setWeakColor(EditorTheme.dimForeground(theme));
        area.forceReparsing(diagnostics);
    }

    @Override
    public boolean requestFocusInWindow() {
        return area.requestFocusInWindow();
    }

    /** Releases the completion popup windows once the tab is closed. */
    void dispose() {
        autoCompletion.uninstall();
    }
}
