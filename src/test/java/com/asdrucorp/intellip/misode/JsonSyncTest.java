package com.asdrucorp.intellip.misode;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class JsonSyncTest {

    @Test
    void comparesByMeaningNotFormatting() {
        assertThat(JsonSync.parse("{\"a\": 1, \"b\": [true]}"))
                .isEqualTo(JsonSync.parse("""
                        {
                            "b": [ true ],
                            "a": 1.0
                        }
                        """));
        assertThat(JsonSync.parse("{\"a\": 1}")).isNotEqualTo(JsonSync.parse("{\"a\": 2}"));
    }

    @Test
    void rejectsBlankInvalidAndLenientJson() {
        assertThat(JsonSync.parse("")).isEmpty();
        assertThat(JsonSync.parse("  \n")).isEmpty();
        assertThat(JsonSync.parse("{\"a\": ")).isEmpty();
        assertThat(JsonSync.parse("{a: 1}")).isEmpty();
        assertThat(JsonSync.parse("{} {}")).isEmpty();
        assertThat(JsonSync.parse("{\"a\": 1,}")).isEmpty();
    }

    @Test
    void editCoversOnlyWhatChanged() {
        String from = """
                {
                  "rolls": 1,
                  "entries": []
                }""";
        String to = """
                {
                  "rolls": 3,
                  "entries": []
                }""";
        JsonSync.TextEdit edit = JsonSync.edit(from, to).orElseThrow();
        assertThat(edit.replacement()).isEqualTo("3");
        assertThat(from.substring(0, edit.start()) + edit.replacement() + from.substring(edit.end())).isEqualTo(to);
    }

    @Test
    void editHandlesInsertionsDeletionsAndRepeats() {
        for (String[] pair : new String[][]{{"aaa", "aaaa"}, {"abc", "ac"}, {"", "{}"}, {"{}", ""}, {"x😀y", "x😃y"}}) {
            JsonSync.TextEdit edit = JsonSync.edit(pair[0], pair[1]).orElseThrow();
            assertThat(pair[0].substring(0, edit.start()) + edit.replacement() + pair[0].substring(edit.end()))
                    .isEqualTo(pair[1]);
        }
        assertThat(JsonSync.edit("same", "same")).isEmpty();
    }
}
