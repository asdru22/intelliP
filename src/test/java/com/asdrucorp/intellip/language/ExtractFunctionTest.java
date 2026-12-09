package com.asdrucorp.intellip.language;

import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class ExtractFunctionTest {

    private static final String TEXT = """
            say a
            say b
            say c
            """;

    @Test
    void selectionGrowsToWholeLinesInTheSourceFunctionsFolder() {
        ExtractFunction.Proposal proposal = ExtractFunction.propose(TEXT, 8, 14, "my_pack:util/math", id -> false)
                .orElseThrow();

        assertThat(proposal.commands()).isEqualTo("say b\nsay c");
        assertThat(proposal.start()).isEqualTo(6);
        assertThat(proposal.end()).isEqualTo(17);
        assertThat(proposal.folder()).isEqualTo("my_pack:util");
        assertThat(proposal.name()).isEqualTo("extracted");
    }

    @Test
    void selectionEndingAtALineStartLeavesThatLineOut() {
        ExtractFunction.Proposal proposal = ExtractFunction.propose(TEXT, 0, 12, "my_pack:tick", id -> false)
                .orElseThrow();

        assertThat(proposal.commands()).isEqualTo("say a\nsay b");
        assertThat(proposal.folder()).isEqualTo("my_pack:");
    }

    @Test
    void noSelectionTakesTheCaretsLine() {
        assertThat(ExtractFunction.propose(TEXT, 7, 7, "my_pack:tick", id -> false).orElseThrow().commands())
                .isEqualTo("say b");
    }

    @Test
    void onlyCommentsAndBlanksGiveNothing() {
        assertThat(ExtractFunction.propose("""
                # note

                say a""", 0, 8, "my_pack:tick", id -> false)).isEmpty();
    }

    @Test
    void takenNamesAreNumbered() {
        Set<String> taken = Set.of("my_pack:util/extracted", "my_pack:util/extracted_2");

        assertThat(ExtractFunction.propose(TEXT, 0, 0, "my_pack:util/math", taken::contains).orElseThrow().name())
                .isEqualTo("extracted_3");
    }

    @Test
    void idJoinsFolderAndName() {
        assertThat(ExtractFunction.id("my_pack:util", "x")).isEqualTo("my_pack:util/x");
        assertThat(ExtractFunction.id("my_pack:util/", "x")).isEqualTo("my_pack:util/x");
        assertThat(ExtractFunction.id("my_pack:", "a/x")).isEqualTo("my_pack:a/x");
    }

    @Test
    void problemsFollowResourceLocationRules() {
        assertThat(ExtractFunction.problem("my_pack:util", "ok_name", "say a")).isNull();
        assertThat(ExtractFunction.problem("util", "x", "say a")).contains("namespace");
        assertThat(ExtractFunction.problem("My:util", "x", "say a")).contains("namespace");
        assertThat(ExtractFunction.problem("my_pack:util", "Bad", "say a")).contains("name");
        assertThat(ExtractFunction.problem("my_pack:util", "", "say a")).isEqualTo("Enter a name");
        assertThat(ExtractFunction.problem("my_pack:util", "x", "# only a comment")).isEqualTo("Nothing to extract");
    }

    @Test
    void callKeepsIndentationAndForwardsMacroArguments() {
        assertThat(ExtractFunction.call("my_pack:x", "  say a\nsay b")).isEqualTo("  function my_pack:x");
        assertThat(ExtractFunction.call("my_pack:x", "$say $(id)\n$tp $(who) $(id)"))
                .isEqualTo("$function my_pack:x {id:\"$(id)\", who:\"$(who)\"}");
        assertThat(ExtractFunction.call("my_pack:x", "say $(id)")).isEqualTo("function my_pack:x");
    }

    @Test
    void contentEndsWithOneLineBreak() {
        assertThat(ExtractFunction.content("say a\r\nsay b")).isEqualTo("say a\nsay b\n");
    }
}
