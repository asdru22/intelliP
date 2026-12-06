package com.asdrucorp.intellip.language.snbt;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class SnbtDocumentTest {

    private static String problem(String snbt) {
        SnbtDocument.Problem p = SnbtDocument.parse(snbt).firstProblem();
        return p == null ? null : p.message() + "@" + p.start() + "-" + p.end();
    }

    @Test
    void validValuesHaveNoProblems() {
        for (String ok : new String[]{
                "{}", "{a:1}", "{a: 1b, b: 2s, c: 3L, d: 1.5f, e: 1d, f: 1.5e3, g: .5, h: 0x1F, i: 0b101, j: 1_000, k: 1ub}",
                "{NoAI:1b,Tags:[\"a\",'b'],CustomName:'{\"text\":\"x\"}'}",
                "[]", "[1,2,3]", "[1,\"a\",{b:2}]", "[B;1b,2b,true]", "[I;1,2,3]", "[L;1L,2L]", "[I;]", "[ I ; 1 ]",
                "true", "false", "bool(1)", "uuid(\"00000000-0000-0000-0000-000000000000\")", "[I;0x10, -5]",
                "foo", "-1.5", "\"a b\"", "'it\\'s'", "{a:1,}", "[1,2,]", "{\"quoted key\":1, 'x':2}",
                "{a:\"\\n\\t\\\\\\\"\\x41\\u0041\\U00000041\\s\"}", "{a:{b:{c:[{d:1}]}}}", "{a:-1b}", "{a:+2}"}) {
            assertThat(problem(ok)).as(ok).isNull();
        }
    }

    @Test
    void keepsOffsetsAndTree() {
        SnbtDocument doc = SnbtDocument.parse("x {a: [1, 2b]} y", 2, 14);
        assertThat(doc.problems()).isEmpty();
        SnbtNode.Compound compound = (SnbtNode.Compound) doc.root();
        assertThat(compound.start()).isEqualTo(2);
        assertThat(compound.end()).isEqualTo(14);
        SnbtNode.Entry a = compound.entry("a");
        assertThat(a.keyStart()).isEqualTo(3);
        SnbtNode.ListNode list = (SnbtNode.ListNode) a.value();
        assertThat(list.elements()).hasSize(2);
        SnbtNode.Number second = (SnbtNode.Number) list.elements().get(1);
        assertThat(second.suffix()).isEqualTo('b');
        assertThat(second.floating()).isFalse();
    }

    @Test
    void reportsEmptyValue() {
        assertThat(problem("{a:}")).startsWith("Unexpected '}'").endsWith("@3-4");
    }

    @Test
    void reportsBadArrayElement() {
        assertThat(problem("[I;1,b]")).isEqualTo("Expected an int in [I;…]@5-6");
        assertThat(problem("[I;1.5]")).startsWith("Expected an int");
        assertThat(problem("[I;true]")).startsWith("Expected an int");
    }

    @Test
    void reportsBadEscapes() {
        assertThat(problem("\"a\\qb\"")).isEqualTo("Invalid escape sequence '\\q'@2-4");
        assertThat(problem("\"\\x4\"")).startsWith("Expected 2 hex digits");
    }

    @Test
    void reportsUnclosed() {
        assertThat(problem("\"abc")).isEqualTo("Unclosed string@0-1");
        assertThat(problem("{a:1")).isEqualTo("Unclosed '{'@0-1");
        assertThat(problem("[1,2")).isEqualTo("Unclosed '['@0-1");
    }

    @Test
    void reportsStructureErrors() {
        assertThat(problem("{a 1}")).startsWith("Expected ':' after key 'a'");
        assertThat(problem("{a:1 b:2}")).isEqualTo("Expected ',' or '}'@5-6");
        assertThat(problem("{a:minecraft:stone}")).startsWith("Expected ',' or '}'");
        assertThat(problem("{a:1}x")).startsWith("Unexpected 'x'");
        assertThat(problem("nope(1)")).startsWith("Unknown function");
        assertThat(problem("{:1}")).startsWith("Expected a key");
    }
}
