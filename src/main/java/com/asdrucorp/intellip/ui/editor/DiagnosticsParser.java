package com.asdrucorp.intellip.ui.editor;

import com.asdrucorp.intellip.language.Diagnostic;
import org.fife.ui.rsyntaxtextarea.RSyntaxDocument;
import org.fife.ui.rsyntaxtextarea.parser.AbstractParser;
import org.fife.ui.rsyntaxtextarea.parser.DefaultParseResult;
import org.fife.ui.rsyntaxtextarea.parser.DefaultParserNotice;
import org.fife.ui.rsyntaxtextarea.parser.ParseResult;
import org.fife.ui.rsyntaxtextarea.parser.ParserNotice;

import java.awt.Color;
import java.util.ArrayList;
import java.util.List;

/**
 * Shows diagnostics pushed by the presenter as squiggles. It computes nothing: RSyntaxTextArea's parser
 * API is only the rendering channel for problems found off the UI thread.
 */
final class DiagnosticsParser extends AbstractParser {

    private volatile List<Diagnostic> diagnostics = List.of();
    private volatile Color color = Color.RED;
    private volatile Color weakColor = Color.GRAY;

    void setDiagnostics(List<Diagnostic> diagnostics) {
        this.diagnostics = List.copyOf(diagnostics);
    }

    /**
     * Keeps the squiggles on their text between an edit and the presenter's next analysis: RSyntaxTextArea reparses
     * on its own timer, and stale offsets would paint problems on the wrong place (or past the end) for a moment.
     * A negative {@code delta} is a removal of {@code -delta} characters at {@code offset}.
     */
    void edited(int offset, int delta) {
        List<Diagnostic> shifted = new ArrayList<>(diagnostics.size());
        for (Diagnostic d : diagnostics) {
            int removedEnd = offset - delta;
            int start = d.start();
            int end = d.end();
            if (delta >= 0) {
                if (start >= offset) {
                    start += delta;
                }
                if (end > offset) {
                    end += delta;
                }
            } else {
                start = start >= removedEnd ? start + delta : Math.min(start, offset);
                end = end >= removedEnd ? end + delta : Math.min(end, offset);
            }
            if (end > start) {
                shifted.add(new Diagnostic(d.line(), start, end, d.message(), d.severity()));
            }
        }
        diagnostics = List.copyOf(shifted);
    }

    void setColor(Color color) {
        this.color = color;
    }

    /** The squiggle of weak warnings: a hint, quieter than a warning. */
    void setWeakColor(Color weakColor) {
        this.weakColor = weakColor;
    }

    @Override
    public ParseResult parse(RSyntaxDocument document, String style) {
        DefaultParseResult result = new DefaultParseResult(this);
        int length = document.getLength();
        for (Diagnostic diagnostic : diagnostics) {
            if (length == 0) {
                break;
            }
            // A problem at the very end of the text (unexpected end of command) squiggles the last character,
            // never a phantom one past the end of the document.
            int start = Math.min(diagnostic.start(), length - 1);
            int end = Math.clamp(diagnostic.end(), start + 1, length);
            int line = document.getDefaultRootElement().getElementIndex(start);
            DefaultParserNotice notice = new DefaultParserNotice(this, diagnostic.message(), line,
                    start, end - start);
            notice.setLevel(switch (diagnostic.severity()) {
                case ERROR -> ParserNotice.Level.ERROR;
                case WARNING -> ParserNotice.Level.WARNING;
                case WEAK_WARNING -> ParserNotice.Level.INFO;
            });
            notice.setColor(diagnostic.severity() == Diagnostic.Severity.WEAK_WARNING ? weakColor : color);
            result.addNotice(notice);
        }
        return result;
    }
}
