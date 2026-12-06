package com.asdrucorp.intellip.language.lang;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class TranslationTableTest {

    private final TranslationTable table = TranslationTable.of(Map.of(
            "it_it", "{\"item.wand\": \"Bacchetta\", \"item.extra\": \"Extra\"}",
            "en_us", "{\"item.wand\": \"Wand\", \"item.ore\": \"Ore\"}",
            "de_de", "{\"item.wand\": \"Zauberstab\", \"item.ore\": "), LangFile.DEFAULT_LANGUAGE);

    @Test
    void defaultLanguageFirstThenAlphabeticalAndDefaultKeysFirst() {
        assertThat(table.languages()).containsExactly("en_us", "de_de", "it_it");
        assertThat(table.keys()).containsExactly("item.wand", "item.ore", "item.extra");
        assertThat(table.invalid()).containsExactly("de_de");
    }

    @Test
    void marksMissingCells() {
        assertThat(table.isMissing("item.ore", "it_it")).isTrue();
        assertThat(table.isMissing("item.extra", "en_us")).isTrue();
        assertThat(table.isMissing("item.wand", "de_de")).isFalse();
        assertThat(table.hasMissing("item.wand")).isFalse();
        assertThat(table.hasMissing("item.ore")).isTrue();
        // item.ore: de_de, it_it; item.extra: en_us, de_de
        assertThat(table.missingCount()).isEqualTo(4);
    }

    @Test
    void fillsFromTheDefaultLanguageElseFromTheFirstLanguageThatHasIt() {
        assertThat(table.fillFor("item.ore", "it_it")).contains(new TranslationTable.Fill("en_us", "Ore"));
        assertThat(table.fillFor("item.extra", "en_us")).contains(new TranslationTable.Fill("it_it", "Extra"));
        assertThat(table.fillFor("item.wand", "it_it")).isEmpty();
    }

    @Test
    void theDefaultLanguageIsAColumnEvenWithoutAFile() {
        TranslationTable withoutDefault = TranslationTable.of(Map.of("fr_fr", "{\"a\": \"A\"}"), "en_us");

        assertThat(withoutDefault.languages()).containsExactly("en_us", "fr_fr");
        assertThat(withoutDefault.isMissing("a", "en_us")).isTrue();
    }

    @Test
    void cellsShowLineBreaksAndBackslashesAsEscapes() {
        String value = "a\\b\nc";

        assertThat(TranslationTable.toCell(value)).isEqualTo("a\\\\b\\nc");
        assertThat(TranslationTable.fromCell(TranslationTable.toCell(value))).isEqualTo(value);
        assertThat(TranslationTable.fromCell("C:\\temp\\")).isEqualTo("C:\\temp\\");
    }
}
