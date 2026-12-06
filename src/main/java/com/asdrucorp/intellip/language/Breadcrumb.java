package com.asdrucorp.intellip.language;

/**
 * One step of the path from a document's top to the caret ({@code pools[0]}, {@code functions[1]}), as the breadcrumb
 * bar under the editor shows it.
 *
 * @param label  what the step is called: the key of a member, with the index of the array item when the caret is in one
 * @param detail what the object there is, from the key it names its type with ({@code set_count}), or null
 * @param start  where the step starts (the member's key, or the item), absolute document offset
 * @param end    where it ends, exclusive
 */
public record Breadcrumb(String label, String detail, int start, int end) {
}
