package com.asdrucorp.intellip.presenter;

import com.asdrucorp.intellip.misode.JsonSync;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.Optional;

/**
 * The editor's JSON as a browser page (misode, Blockbench) gets it: the text to send and the value it means, which the
 * presenter compares with what the page last showed, since each side formats JSON its own way.
 */
record PageJson(String text, JsonElement value) {

    /** The editor's {@code text} for the page: a blank file is an empty object; empty when it is not valid JSON. */
    static Optional<PageJson> fromEditor(String text) {
        if (text.isBlank()) {
            return Optional.of(new PageJson("{}", new JsonObject()));
        }
        return JsonSync.parse(text).map(value -> new PageJson(text, value));
    }

    /** The notice above {@code page} while the editor's JSON has errors. */
    static String invalidNotice(String page) {
        return "The JSON has errors: " + page + " shows the last valid version";
    }
}
