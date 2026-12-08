package com.asdrucorp.intellip.language;

/** Supplies the languages of the Minecraft version that is active right now, without a project. */
@FunctionalInterface
public interface LanguagesProvider {
    Languages languages();
}
