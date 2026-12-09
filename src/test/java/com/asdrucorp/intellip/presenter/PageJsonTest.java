package com.asdrucorp.intellip.presenter;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class PageJsonTest {

    @Test
    void blankTextIsAnEmptyObject() {
        assertThat(PageJson.fromEditor("  \n")).contains(new PageJson("{}", new JsonObject()));
    }

    @Test
    void validTextIsSentAsWritten() {
        String text = """
                {
                  "a": 1
                }""";
        assertThat(PageJson.fromEditor(text)).contains(new PageJson(text, JsonParser.parseString("{\"a\":1}")));
    }

    @Test
    void invalidTextIsNotSent() {
        assertThat(PageJson.fromEditor("{\"a\": ")).isEmpty();
    }
}
