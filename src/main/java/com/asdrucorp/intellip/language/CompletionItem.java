package com.asdrucorp.intellip.language;

/**
 * One completion proposal.
 *
 * @param label      what the popup shows
 * @param insertText what replaces the text between {@link CompletionResult#replaceStart()} and the caret
 * @param detail     secondary text, e.g. {@code <targets> minecraft:entity}
 * @param kind       whether the proposal is a fixed literal or a value for an argument
 */
public record CompletionItem(String label, String insertText, String detail, Kind kind) {

    public enum Kind { COMMAND, LITERAL, VALUE }
}
