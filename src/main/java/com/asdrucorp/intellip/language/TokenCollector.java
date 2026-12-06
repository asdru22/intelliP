package com.asdrucorp.intellip.language;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Collects tokens in any order and returns them sorted, non-empty and non-overlapping. */
public final class TokenCollector implements TokenSink {

    private final List<SemanticToken> tokens = new ArrayList<>();

    @Override
    public void token(int start, int end, TokenKind kind) {
        if (end > start) {
            tokens.add(new SemanticToken(start, end - start, kind));
        }
    }

    public List<SemanticToken> build() {
        tokens.sort(Comparator.comparingInt(SemanticToken::start));
        List<SemanticToken> result = new ArrayList<>(tokens.size());
        int covered = 0;
        for (SemanticToken token : tokens) {
            int start = Math.max(token.start(), covered);
            if (token.end() > start) {
                result.add(new SemanticToken(start, token.end() - start, token.kind()));
                covered = token.end();
            }
        }
        return List.copyOf(result);
    }
}
