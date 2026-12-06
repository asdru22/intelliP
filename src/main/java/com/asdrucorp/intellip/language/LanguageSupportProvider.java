package com.asdrucorp.intellip.language;

/** Supplies the language support that is active right now. */
@FunctionalInterface
public interface LanguageSupportProvider {
    LanguageSupport languageSupport();
}
