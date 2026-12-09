package com.asdrucorp.intellip.language;

import com.asdrucorp.intellip.language.argument.ArgumentTypeFactory;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** 26.4 reports write {@code "argument": {"type": "minecraft:integer", "min": 0}} instead of parser + properties. */
class CommandTreeLoaderNewFormatTest {

    private static final String REPORT = """
            {"type": "root", "children": {
              "foo": {"type": "literal", "children": {
                "n": {"type": "argument", "argument": {"type": "minecraft:integer", "min": 0, "max": 5},
                      "executable": true, "permissions": {"type": "minecraft:always_pass"}},
                "w": {"type": "literal", "children": {"x": {"type": "argument", "argument": {"type": "minecraft:greedy_string"}, "executable": true}}}
              }},
              "one": {"type": "literal", "children": {
                "e": {"type": "argument", "argument": {"type": "minecraft:entity", "players_only": true, "single_result": true},
                      "executable": true}}}}}
            """;

    @Test
    void loadsArgumentTypeObject() {
        CommandGrammar grammar = new CommandTreeLoader(new ArgumentTypeFactory(GameKnowledge.EMPTY
                .withRegistries(RegistryData.fromReport(
                FallbackGrammar.read("/minecraft/fallback/registries.json")))))
                .load(JsonParser.parseString(REPORT).getAsJsonObject(), "test");
        assertThat(grammar.dispatcher().parse("foo 3", null).getExceptions()).isEmpty();
        assertThat(grammar.dispatcher().parse("foo 9", null).getExceptions()).isNotEmpty();
        // single_result and players_only are the old amount and type properties
        assertThat(grammar.dispatcher().parse("one @p", null).getExceptions()).isEmpty();
        assertThat(grammar.dispatcher().parse("one @a", null).getExceptions()).isNotEmpty();
        assertThat(grammar.dispatcher().parse("one @n", null).getExceptions()).isNotEmpty();
    }
}
