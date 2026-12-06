/*
 * Test fixture: a stand-in with the same bytecode shape as the game or library class of the same name, so the readers
 * in com.asdrucorp.intellip.language.bytecode are tested without the server jar (no network in tests, ever).
 */
package com.mojang.serialization;

import java.util.function.Supplier;

public interface DataResult<R> {

    static <R> DataResult<R> success(R result) {
        return new DataResult<>() { };
    }

    static <R> DataResult<R> error(Supplier<String> message) {
        return new DataResult<>() { };
    }
}
