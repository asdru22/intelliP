package com.asdrucorp.intellip.language;

/** Receives highlighted ranges. {@code start}/{@code end} are line offsets, end exclusive. */
@FunctionalInterface
public interface TokenSink {
    void token(int start, int end, TokenKind kind);
}
