package com.asdrucorp.intellip.language.snbt;

import java.util.List;

/**
 * A node of a parsed SNBT value. {@code start} / {@code end} are offsets into the text that was parsed
 * ({@code end} exclusive), so callers can point diagnostics and completion at any part of the tree.
 */
public sealed interface SnbtNode {

    int start();

    int end();

    /** {@code {key: value, …}}. */
    record Compound(int start, int end, List<Entry> entries) implements SnbtNode {
        public Entry entry(String key) {
            return entries.stream().filter(e -> e.key().equals(key)).findFirst().orElse(null);
        }
    }

    /** One {@code key: value} pair. {@code key} is unescaped; {@code value} is null when the text ends first. */
    record Entry(String key, int keyStart, int keyEnd, SnbtNode value) {
    }

    /** {@code [a, b]}, elements of any type. */
    record ListNode(int start, int end, List<SnbtNode> elements) implements SnbtNode {
    }

    /** {@code [B; …]}, {@code [I; …]} or {@code [L; …]}. */
    record ArrayNode(int start, int end, char type, List<SnbtNode> elements) implements SnbtNode {
    }

    /** A quoted or unquoted string; {@code value} is unescaped. */
    record Text(int start, int end, String value, boolean quoted) implements SnbtNode {
    }

    /** A number as written. {@code suffix} is the type letter ({@code b s l i f d}, lower case) or 0 when absent. */
    record Number(int start, int end, String text, char suffix, boolean floating) implements SnbtNode {
    }

    record Bool(int start, int end, boolean value) implements SnbtNode {
    }

    /** {@code bool(…)} or {@code uuid(…)}. */
    record Call(int start, int end, String name, SnbtNode argument) implements SnbtNode {
    }
}
