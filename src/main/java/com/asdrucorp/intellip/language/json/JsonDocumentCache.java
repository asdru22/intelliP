package com.asdrucorp.intellip.language.json;

/**
 * The last text parsed and its {@link JsonDocument}: highlighting, diagnostics, completion, links and the outline all ask
 * for the same text in turn, so it is parsed once.
 */
final class JsonDocumentCache {

    private volatile Parsed parsed;

    private record Parsed(String text, JsonDocument document) {
    }

    JsonDocument parse(String text) {
        Parsed last = parsed;
        if (last != null && last.text().equals(text)) {
            return last.document();
        }
        JsonDocument document = JsonDocument.parse(text);
        parsed = new Parsed(text, document);
        return document;
    }
}
