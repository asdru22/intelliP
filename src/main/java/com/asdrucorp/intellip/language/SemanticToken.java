package com.asdrucorp.intellip.language;

/** A highlighted range inside a single line. Offsets are relative to the start of the line. */
public record SemanticToken(int start, int length, TokenKind kind) {

    public SemanticToken {
        if (start < 0 || length < 0) {
            throw new IllegalArgumentException("Negative token bounds: " + start + "+" + length);
        }
    }

    public int end() {
        return start + length;
    }
}
