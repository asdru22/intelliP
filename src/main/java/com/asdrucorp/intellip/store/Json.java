package com.asdrucorp.intellip.store;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

/**
 * The IDE's shared {@link Gson} instances (thread-safe, so one of each is enough). Neither escapes HTML characters:
 * text the IDE writes keeps {@code <}, {@code >}, {@code =}, {@code &} and {@code '} as typed.
 */
public final class Json {

    /** Indented with 2 spaces: the form of every JSON file the IDE writes. */
    public static final Gson PRETTY = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

    /** One line: for quoting a value into JSON, a function line or JavaScript. */
    public static final Gson COMPACT = new GsonBuilder().disableHtmlEscaping().create();

    private Json() {
    }
}
