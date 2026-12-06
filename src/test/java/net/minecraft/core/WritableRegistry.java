/*
 * Test fixture: a stand-in with the same bytecode shape as the game or library class of the same name, so the readers
 * in com.asdrucorp.intellip.language.bytecode are tested without the server jar (no network in tests, ever).
 */
package net.minecraft.core;

/** What 26.4 hands to a registry's bootstrap method. */
public interface WritableRegistry<T> extends Registry<T> {
}
