package com.asdrucorp.intellip.ui.editor;

import com.asdrucorp.intellip.language.LanguageSupport;
import com.asdrucorp.intellip.language.SemanticToken;
import com.asdrucorp.intellip.language.TokenKind;
import org.fife.ui.rsyntaxtextarea.Token;
import org.fife.ui.rsyntaxtextarea.TokenMakerBase;
import org.fife.ui.rsyntaxtextarea.TokenTypes;

import javax.swing.text.Segment;
import java.util.List;

/**
 * Adapts {@link LanguageSupport#highlightLine} to RSyntaxTextArea's per-line token pipeline, for whichever language the
 * presenter handed over (functions, JSON, plain text). This is the only place that maps {@link TokenKind} to
 * RSyntaxTextArea token types; colors live in {@link EditorTheme}.
 */
public final class McFunctionTokenMaker extends TokenMakerBase {

    private volatile LanguageSupport languageSupport;

    public void setLanguageSupport(LanguageSupport languageSupport) {
        this.languageSupport = languageSupport;
    }

    static int tokenType(TokenKind kind) {
        return switch (kind) {
            case COMMAND -> TokenTypes.RESERVED_WORD;
            case LITERAL -> TokenTypes.RESERVED_WORD_2;
            case SELECTOR -> TokenTypes.VARIABLE;
            case NUMBER -> TokenTypes.LITERAL_NUMBER_DECIMAL_INT;
            case COORDINATE -> TokenTypes.LITERAL_NUMBER_FLOAT;
            case RESOURCE_LOCATION -> TokenTypes.FUNCTION;
            case STRING -> TokenTypes.LITERAL_STRING_DOUBLE_QUOTE;
            case NBT_KEY -> TokenTypes.MARKUP_TAG_ATTRIBUTE;
            case BOOLEAN -> TokenTypes.LITERAL_BOOLEAN;
            case OPERATOR -> TokenTypes.OPERATOR;
            case IDENTIFIER -> TokenTypes.ANNOTATION;
            case TEXT -> TokenTypes.LITERAL_CHAR;
            case PUNCTUATION -> TokenTypes.SEPARATOR;
            case COMMENT -> TokenTypes.COMMENT_EOL;
            case MACRO -> TokenTypes.PREPROCESSOR;
            case ERROR -> TokenTypes.ERROR_IDENTIFIER;
            case PLAIN -> TokenTypes.IDENTIFIER;
        };
    }

    @Override
    public Token getTokenList(Segment text, int initialTokenType, int startOffset) {
        resetTokenList();
        LanguageSupport support = languageSupport;
        String line = new String(text.array, text.offset, text.count);
        List<SemanticToken> tokens = support == null ? List.of() : support.highlightLine(line);
        int position = 0;
        for (SemanticToken token : tokens) {
            if (token.end() > text.count) {
                break;
            }
            addGap(text, position, token.start(), startOffset);
            add(text, token.start(), token.end(), tokenType(token.kind()), startOffset);
            position = token.end();
        }
        addGap(text, position, text.count, startOffset);
        addNullToken();
        return firstToken;
    }

    /** Unhighlighted text: whitespace runs become WHITESPACE tokens, everything else IDENTIFIER. */
    private void addGap(Segment text, int from, int to, int startOffset) {
        int i = from;
        while (i < to) {
            boolean whitespace = Character.isWhitespace(text.array[text.offset + i]);
            int j = i;
            while (j < to && Character.isWhitespace(text.array[text.offset + j]) == whitespace) {
                j++;
            }
            add(text, i, j, whitespace ? TokenTypes.WHITESPACE : TokenTypes.IDENTIFIER, startOffset);
            i = j;
        }
    }

    private void add(Segment text, int start, int end, int type, int startOffset) {
        addToken(text.array, text.offset + start, text.offset + end - 1, type, startOffset + start);
    }

    @Override
    public String[] getLineCommentStartAndEnd(int languageIndex) {
        LanguageSupport support = languageSupport;
        String comment = support == null ? null : support.lineComment();
        return comment == null ? null : new String[]{comment, null};
    }

    /**
     * The brackets RSyntaxTextArea matches. Its default is none (only its JFlex C-style token makers list any), which
     * turns bracket matching off whatever the text area's settings say.
     */
    @Override
    public String getBracketPairs() {
        return "{}[]()";
    }

    @Override
    public boolean getCurlyBracesDenoteCodeBlocks(int languageIndex) {
        LanguageSupport support = languageSupport;
        return support != null && support.indentsBlocks();
    }

    @Override
    public boolean getShouldIndentNextLineAfter(Token token) {
        LanguageSupport support = languageSupport;
        return support != null && support.indentsBlocks() && token != null
                && (token.isSingleChar(TokenTypes.SEPARATOR, '{') || token.isSingleChar(TokenTypes.SEPARATOR, '['));
    }

    @Override
    public boolean getMarkOccurrencesOfTokenType(int type) {
        return false;
    }

}
