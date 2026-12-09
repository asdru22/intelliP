package com.asdrucorp.intellip.language.json;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class JsonFormatterTest {

    @Test
    void indentsTwoSpacesPerLevel() {
        assertThat(JsonFormatter.format("{\"type\":\"minecraft:chest\",\"pools\":[{\"rolls\":1}]}")).hasValue("""
                {
                  "type": "minecraft:chest",
                  "pools": [
                    {
                      "rolls": 1
                    }
                  ]
                }""");
    }

    @Test
    void keepsEmptyBlocksLiteralsAndTheFinalLineBreak() {
        assertThat(JsonFormatter.format("{ \"a\" : { } , \"b\":[ ], \"c\": \"x\\\"{,\", \"d\": 1.50e3, \"e\": null }\n"))
                .hasValue("""
                        {
                          "a": {},
                          "b": [],
                          "c": "x\\"{,",
                          "d": 1.50e3,
                          "e": null
                        }
                        """);
    }

    @Test
    void formattedTextFormatsToItself() {
        String once = JsonFormatter.format("[1,{\"a\":[true,false]},\"s\"]").orElseThrow();
        assertThat(JsonFormatter.format(once)).hasValue(once);
    }

    @Test
    void refusesInvalidOrEmptyJson() {
        assertThat(JsonFormatter.format("{\"a\": }")).isEmpty();
        assertThat(JsonFormatter.format("  ")).isEmpty();
    }
}
