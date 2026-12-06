package com.asdrucorp.intellip.language.argument;

import com.asdrucorp.intellip.language.TokenKind;
import com.asdrucorp.intellip.language.TokenSink;
import com.mojang.brigadier.StringReader;

/** {@code minecraft:message}: the rest of the line. Selectors inside it are resolved by the game, so they are highlighted. */
public final class MessageArgument extends TextArgument {

    @Override
    public TokenKind kind() {
        return TokenKind.TEXT;
    }

    @Override
    protected void read(StringReader reader) {
        reader.setCursor(reader.getTotalLength());
    }

    @Override
    public void highlight(String line, int start, int end, TokenSink sink) {
        int textStart = start;
        int i = start;
        while (i < end) {
            boolean selector = line.charAt(i) == '@' && i + 1 < end && "aenprs".indexOf(line.charAt(i + 1)) >= 0
                    && (i == start || Readers.isWhitespace(line.charAt(i - 1)));
            if (selector) {
                sink.token(textStart, i, TokenKind.TEXT);
                int selectorEnd = i + 2;
                if (selectorEnd < end && line.charAt(selectorEnd) == '[') {
                    int groupEnd = Readers.findGroupEnd(line, selectorEnd, end);
                    selectorEnd = groupEnd < 0 ? end : groupEnd;
                }
                EntityArgument.highlightSelector(line, i, selectorEnd, sink);
                i = selectorEnd;
                textStart = i;
            } else {
                i++;
            }
        }
        sink.token(textStart, end, TokenKind.TEXT);
    }
}
