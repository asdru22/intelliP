package com.asdrucorp.intellip.language;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

/** Ctrl+click links from resource references to the project's data pack files. */
class DocumentLinkTest {

    private static final DataPackContents VANILLA = DataPackContents.of(List.of("minecraft/advancement/story/root.json"));

    private final Languages languages = new Languages(FallbackGrammar.grammar(), GameKnowledge.EMPTY
            .withResources(new DataResources(FallbackGrammar.layout(), VANILLA))).withDataPackFiles(List.of(
            "my_pack/function/tick.mcfunction",
            "my_pack/function/util/math.mcfunction",
            "minecraft/function/hello.mcfunction",
            "minecraft/tags/function/load.json",
            "my_pack/loot_table/treasure.json"));
    private final LanguageSupport support = languages.functions();

    private Optional<DocumentLink> linkAt(String text, String fragment) {
        return support.linkAt(text, text.indexOf(fragment));
    }

    @Test
    void functionReferenceLinksToItsFile() {
        String text = "say hi\nfunction my_pack:util/math";

        DocumentLink link = linkAt(text, "util").orElseThrow();

        assertThat(link).isEqualTo(new DocumentLink(text.indexOf("my_pack"), text.length(), "my_pack:util/math",
                "my_pack/function/util/math.mcfunction"));
    }

    @Test
    void translateKeysInTextComponentsAreTranslationLinks() {
        String snbt = "tellraw @a {translate:'item.brt.minigun',color:'red'}";
        String json = "tellraw @a {\"translate\": \"item.brt.minigun\"}";

        assertThat(linkAt(snbt, "minigun")).contains(
                DocumentLink.translation(snbt.indexOf("'item"), snbt.indexOf("',color") + 1, "item.brt.minigun"));
        assertThat(linkAt(json, "minigun").map(DocumentLink::path)).contains("item.brt.minigun");
        assertThat(linkAt(snbt, "red")).isEmpty();
        assertThat(support.highlightLine(snbt)).anySatisfy(token ->
                assertThat(token.start()).isEqualTo(linkAt(snbt, "minigun").orElseThrow().start()));
    }

    @Test
    void componentValuesNamingResourcePackFilesLink() {
        LanguageSupport withAssets = languages.withResourcePackFiles(List.of("demo/font/neon.json")).functions();
        String snbt = "tellraw @a {text:\"hi\",font:\"demo:neon\"}";
        String json = "tellraw @a {\"text\": \"hi\", \"font\": \"demo:neon\"}";

        assertThat(withAssets.linkAt(snbt, snbt.indexOf("neon")).map(DocumentLink::path)).contains("demo/font/neon.json");
        assertThat(withAssets.linkAt(json, json.indexOf("neon")).map(DocumentLink::path)).contains("demo/font/neon.json");
        assertThat(support.linkAt(snbt, snbt.indexOf("neon"))).isEmpty();
    }

    @Test
    void linkStartsAtTheTokenRSyntaxTextAreaUnderlines() {
        String line = "function my_pack:tick";
        int start = linkAt(line, "tick").orElseThrow().start();

        assertThat(support.highlightLine(line)).anySatisfy(token -> {
            assertThat(token.start()).isEqualTo(start);
            assertThat(token.kind()).isEqualTo(TokenKind.RESOURCE_LOCATION);
        });
    }

    @Test
    void tagsLinkToTheTagFileAndIdsDefaultToMinecraft() {
        assertThat(linkAt("function #minecraft:load", "load").orElseThrow().path())
                .isEqualTo("minecraft/tags/function/load.json");
        assertThat(linkAt("function hello", "hello").orElseThrow().path())
                .isEqualTo("minecraft/function/hello.mcfunction");
    }

    @Test
    void referencesAfterExecuteRunAndInOtherCommands() {
        assertThat(linkAt("execute as @a run function my_pack:tick", "my_pack")).isPresent();
        assertThat(linkAt("loot give @s loot my_pack:treasure", "treasure").orElseThrow().path())
                .isEqualTo("my_pack/loot_table/treasure.json");
    }

    @Test
    void vanillaTargetsLinkToTheVanillaFile() {
        // built into the game (in the server jar): opened read-only from the jar
        DocumentLink link = linkAt("advancement grant @s only minecraft:story/root", "story").orElseThrow();
        assertThat(link.path()).isEqualTo("minecraft/advancement/story/root.json");
        assertThat(link.exists()).isTrue();
    }

    @Test
    void noLinkWithoutAFile() {
        // missing, or not a resource reference at all
        assertThat(linkAt("say my_pack:tick", "my_pack")).isEmpty();
        assertThat(linkAt("function my_pack:tick", "function")).isEmpty();
        assertThat(support.linkAt("function my_pack:tick", 999)).isEmpty();
    }

    @Test
    void crlfLinesWork() {
        String text = "say a\r\nfunction my_pack:tick\r\n";

        assertThat(linkAt(text, "tick").orElseThrow().end()).isEqualTo(text.indexOf("\r\n", 7));
    }

    @Test
    void missingFunctionStillLinksButIsMarkedMissing() {
        DocumentLink link = linkAt("function my_pack:nope", "nope").orElseThrow();

        assertThat(link.exists()).isFalse();
        assertThat(link.path()).isEqualTo("my_pack/function/nope.mcfunction");
    }

    @Test
    void anyMissingDataPackFileStillLinksButIsMarkedMissing() {
        DocumentLink link = linkAt("loot give @s loot my_pack:missing", "missing").orElseThrow();

        assertThat(link.exists()).isFalse();
        assertThat(link.path()).isEqualTo("my_pack/loot_table/missing.json");
        assertThat(linkAt("loot give @s loot minecraft:missing", "missing")).isEmpty();
    }

    @Test
    void functionWordIsFoundOnlyInFunctionArguments() {
        assertThat(support.functionWordAt("function this", 13)).contains(new LanguageSupport.Word(9, 13, "this"));
        // Caret inside the word: the word is still the whole token.
        assertThat(support.functionWordAt("function /test", 11)).contains(new LanguageSupport.Word(9, 14, "/test"));
        assertThat(support.functionWordAt("execute as @s run function /x", 29))
                .contains(new LanguageSupport.Word(27, 29, "/x"));
        assertThat(support.functionWordAt("say this", 8)).isEmpty();
    }
}
