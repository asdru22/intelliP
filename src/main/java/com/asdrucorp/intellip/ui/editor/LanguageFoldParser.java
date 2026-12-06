package com.asdrucorp.intellip.ui.editor;

import com.asdrucorp.intellip.language.FoldRegion;
import com.asdrucorp.intellip.language.LanguageSupport;
import org.fife.ui.rsyntaxtextarea.RSyntaxTextArea;
import org.fife.ui.rsyntaxtextarea.folding.Fold;
import org.fife.ui.rsyntaxtextarea.folding.FoldParser;
import org.fife.ui.rsyntaxtextarea.folding.FoldParserManager;
import org.fife.ui.rsyntaxtextarea.folding.FoldType;

import javax.swing.text.BadLocationException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

/**
 * Adapter from the language port's {@link LanguageSupport#folds} to RSyntaxTextArea's folding. RSyntaxTextArea picks a
 * fold parser by the text area's syntax style, from one global table, so every editor uses this one parser under its
 * own style name, and each text area carries the language support it folds with as a client property.
 */
final class LanguageFoldParser implements FoldParser {

    /** The syntax style name editors use: only picks this parser (the token maker is installed directly). */
    static final String STYLE = "text/x-intellip";
    private static final String LANGUAGE = "intellip.foldLanguage";

    static {
        FoldParserManager.get().addFoldParserMapping(STYLE, new LanguageFoldParser());
    }

    private LanguageFoldParser() {
    }

    /** Makes {@code area} fold with this parser; call before installing the token maker, which the style replaces. */
    static void install(RSyntaxTextArea area) {
        area.setSyntaxEditingStyle(STYLE);
        area.setCodeFoldingEnabled(true);
    }

    /** Folds {@code area} by {@code language} from now on, at once. */
    static void setLanguage(RSyntaxTextArea area, LanguageSupport language) {
        area.putClientProperty(LANGUAGE, language);
        area.getFoldManager().reparse();
    }

    @Override
    public List<Fold> getFolds(RSyntaxTextArea area) {
        if (!(area.getClientProperty(LANGUAGE) instanceof LanguageSupport language)) {
            return List.of();
        }
        List<Fold> folds = new ArrayList<>();
        // Regions come outer first; the stack holds the folds still open at the current region's start.
        Deque<Fold> open = new ArrayDeque<>();
        try {
            for (FoldRegion region : language.folds(area.getText())) {
                while (!open.isEmpty() && open.peek().getEndOffset() < region.start()) {
                    open.pop();
                }
                Fold fold = open.isEmpty() ? new Fold(FoldType.CODE, area, region.start())
                        : open.peek().createChild(FoldType.CODE, region.start());
                fold.setEndOffset(region.end());
                if (open.isEmpty()) {
                    folds.add(fold);
                }
                open.push(fold);
            }
        } catch (BadLocationException e) {
            // The text changed while folding: the next reparse gets it right.
        }
        return folds;
    }
}
