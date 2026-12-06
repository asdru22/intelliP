package com.asdrucorp.intellip.language;

/**
 * A problem found in a document. Offsets are absolute document offsets, end exclusive.
 * {@code line} is zero-based.
 */
public record Diagnostic(int line, int start, int end, String message, Severity severity) {

    /**
     * How bad a problem is. A weak warning is a hint that may well be fine (an objective created by another pack or by
     * hand), shown more quietly than a warning.
     */
    public enum Severity { ERROR, WARNING, WEAK_WARNING }

}
