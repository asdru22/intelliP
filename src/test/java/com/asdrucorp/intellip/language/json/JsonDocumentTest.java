package com.asdrucorp.intellip.language.json;

import static java.util.Objects.requireNonNull;
import com.asdrucorp.intellip.language.json.JsonNode.ArrayNode;
import com.asdrucorp.intellip.language.json.JsonNode.LiteralNode;
import com.asdrucorp.intellip.language.json.JsonNode.NumberNode;
import com.asdrucorp.intellip.language.json.JsonNode.ObjectNode;
import com.asdrucorp.intellip.language.json.JsonNode.StringNode;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class JsonDocumentTest {

    private static JsonDocument.Problem onlyProblem(String text) {
        JsonDocument document = JsonDocument.parse(text);
        assertThat(document.problems()).hasSize(1);
        return document.problems().getFirst();
    }

    @Test
    void validDocumentHasATreeWithOffsetsAndNoProblems() {
        String text = "{\"a\": [1, true, null], \"b\": {\"c\": \"x\\\"y\"}}";
        JsonDocument document = JsonDocument.parse(text);

        assertThat(document.problems()).isEmpty();
        ObjectNode root = (ObjectNode) document.root();
        assertThat(root.closed()).isTrue();
        assertThat(root.start()).isZero();
        assertThat(root.end()).isEqualTo(text.length());
        ArrayNode array = (ArrayNode) requireNonNull(root.get("a"));
        assertThat(array.items()).hasSize(3);
        assertThat(array.items().get(0)).isInstanceOf(NumberNode.class);
        assertThat(((LiteralNode) array.items().get(1)).isKeyword()).isTrue();
        StringNode c = (StringNode) requireNonNull(((ObjectNode) requireNonNull(root.get("b"))).get("c"));
        assertThat(c.value()).isEqualTo("x\"y");
        assertThat(text.substring(c.start(), c.end())).isEqualTo("\"x\\\"y\"");
    }

    @Test
    void emptyDocumentHasNoRootAndNoProblems() {
        assertThat(JsonDocument.parse("  \n").root()).isNull();
        assertThat(JsonDocument.parse("").problems()).isEmpty();
    }

    @Test
    void trailingCommaIsAnErrorOnTheComma() {
        String text = "{\"a\": 1,}";
        JsonDocument.Problem problem = onlyProblem(text);
        assertThat(problem.message()).contains("Trailing comma");
        assertThat(problem.start()).isEqualTo(text.indexOf(','));
        assertThat(onlyProblem("[1, 2,]").message()).contains("Trailing comma");
    }

    @Test
    void missingCommaIsReportedAndTheRestStillParses() {
        String text = """
                {"a": 1
                 "b": 2}""";
        JsonDocument document = JsonDocument.parse(text);

        assertThat(document.problems()).singleElement()
                .satisfies(p -> assertThat(p.message()).isEqualTo("Expected ',' or '}'"));
        assertThat(((ObjectNode) document.root()).members()).hasSize(2);
    }

    @Test
    void unclosedObjectsAndStringsAreReported() {
        JsonDocument document = JsonDocument.parse("{\"a\": {\"b\": \"x");
        assertThat(document.problems()).extracting(JsonDocument.Problem::message)
                .contains("Missing closing quote", "'{' is never closed");
        ObjectNode root = (ObjectNode) document.root();
        assertThat(root.closed()).isFalse();
        StringNode x = (StringNode) requireNonNull(((ObjectNode) requireNonNull(root.get("a"))).get("b"));
        assertThat(x.closed()).isFalse();
        assertThat(x.value()).isEqualTo("x");
    }

    @Test
    void strictJsonRejectsCommentsUnquotedKeysSingleQuotesAndBadNumbers() {
        assertThat(onlyProblem("""
                {"a": 1 // note
                }""").message()).contains("Comments are not allowed");
        assertThat(onlyProblem("{a: 1}").message()).contains("Keys must be in double quotes");
        assertThat(JsonDocument.parse("{\"a\": 'x'}").problems()).extracting(JsonDocument.Problem::message)
                .contains("Strings must be in double quotes");
        assertThat(onlyProblem("[01]").message()).contains("Invalid number");
        assertThat(onlyProblem("[\"\\q\"]").message()).contains("Invalid escape");
        assertThat(onlyProblem("{\"a\": stone}").message()).contains("strings must be in double quotes");
    }

    @Test
    void contentAfterTheValueIsAnError() {
        assertThat(onlyProblem("{} {}").message()).contains("after the end");
    }

    @Test
    void anMcfunctionLineIsNotJson() {
        assertThat(JsonDocument.parse("say hello world").problems()).isNotEmpty();
    }

    @Test
    void garbageNeverThrows() {
        for (String text : new String[]{"}", "]]]", "{:", "[,", "{\"a\"", "{\"a\":", "\"", "{\"a\" 1}", "[}", "{]"}) {
            assertThat(JsonDocument.parse(text).problems()).as(text).isNotEmpty();
        }
    }
}
