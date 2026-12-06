package com.asdrucorp.intellip.language;

import java.util.List;

/**
 * One row of a document's structure, as the Structure tool window shows it: a JSON member ({@code pools}) or array item
 * ({@code [0]}) and what is inside it.
 *
 * @param label    the member's key, or the item's index in brackets
 * @param detail   what the value is: an object's type ({@code set_count}), a scalar's text, or null
 * @param kind     what kind of value it holds
 * @param start    where the row starts in the document (the key, or the item), absolute offset
 * @param end      where its value ends, exclusive
 * @param children the rows inside an object or array value, in document order
 */
public record OutlineNode(String label, String detail, Kind kind, int start, int end, List<OutlineNode> children) {

    public enum Kind { OBJECT, ARRAY, VALUE }

    public OutlineNode {
        children = List.copyOf(children);
    }

    /** Whether {@code offset} lies in this row: its key, its value or between them. */
    public boolean contains(int offset) {
        return start <= offset && offset <= end;
    }
}
