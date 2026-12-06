package com.asdrucorp.intellip.language;

/**
 * A block of a document the editor can fold away: from the character that opens it ({@code start}, its line stays
 * visible) to the character that closes it ({@code end}, inclusive). Absolute document offsets.
 */
public record FoldRegion(int start, int end) {
}
