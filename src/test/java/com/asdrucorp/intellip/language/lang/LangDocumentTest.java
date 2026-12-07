package com.asdrucorp.intellip.language.lang;

import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class LangDocumentTest {

    @Test
    void parsesStringEntriesInFileOrderAndTheLastOfADuplicate() {
        LangDocument document = LangDocument.parse("""
                {
                  "item.demo.wand": "Wand",
                  "block.demo.ore": "Ore",
                  "item.demo.wand": "Magic Wand",
                  "count": 3
                }
                """);

        assertThat(document.valid()).isTrue();
        assertThat(document.entries()).containsExactly(
                Map.entry("block.demo.ore", "Ore"), Map.entry("item.demo.wand", "Magic Wand"));
    }

    @Test
    void brokenOrNonObjectFilesAreInvalidButKeepWhatParsed() {
        LangDocument broken = LangDocument.parse("{\n  \"a\": \"A\",\n  \"b\": \n}");
        assertThat(broken.valid()).isFalse();
        assertThat(broken.entries()).containsOnlyKeys("a");
        assertThat(LangDocument.parse("[]").valid()).isFalse();
        assertThat(LangDocument.parse("  ").valid()).isTrue();
        assertThatThrownBy(() -> broken.with("c", "C")).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void replacesAnExistingValueInPlace() {
        String text = "{\n    \"a\": \"A\",\n    \"b\": \"B\"\n}\n";

        assertThat(LangDocument.parse(text).with("a", "Ä \"quoted\" <tag> §6")).isEqualTo(
                "{\n    \"a\": \"Ä \\\"quoted\\\" <tag> §6\",\n    \"b\": \"B\"\n}\n");
    }

    @Test
    void appendsANewKeyIndentedLikeTheLastOne() {
        String text = "{\n\t\"a\": \"A\",\n\t\"b\": \"B\"\n}\n";

        assertThat(LangDocument.parse(text).with("c", "line\nbreak")).isEqualTo(
                "{\n\t\"a\": \"A\",\n\t\"b\": \"B\",\n\t\"c\": \"line\\nbreak\"\n}\n");
    }

    @Test
    void fillsEmptyObjectsBlankFilesAndOneLineObjects() {
        assertThat(LangDocument.parse("{}").with("a", "A")).isEqualTo("{\n  \"a\": \"A\"\n}");
        assertThat(LangDocument.parse("").with("a", "A")).isEqualTo("{\n  \"a\": \"A\"\n}\n");
        assertThat(LangDocument.parse("{\"a\": \"A\"}").with("b", "B")).isEqualTo("{\"a\": \"A\", \"b\": \"B\"}");
    }

    @Test
    void languageFilesAreJsonFilesOfALangFolderInAssets() {
        Path file = Path.of("pack", "assets", "demo", "lang", "it_it.json");

        assertThat(LangFile.of(file)).contains(new LangFile(file.getParent(), "it_it"));
        assertThat(LangFile.of(file).orElseThrow().fileOf("en_us")).isEqualTo(file.resolveSibling("en_us.json"));
        assertThat(LangFile.of(Path.of("pack", "data", "demo", "lang", "it_it.json"))).isEmpty();
        assertThat(LangFile.of(Path.of("pack", "assets", "demo", "lang", "notes.txt"))).isEmpty();
        assertThat(LangFile.of(Path.of("lang", "en_us.json"))).isEmpty();
        assertThat(LangFile.of(null)).isEmpty();
    }
}
