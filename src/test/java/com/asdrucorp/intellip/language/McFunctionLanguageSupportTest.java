package com.asdrucorp.intellip.language;

import com.asdrucorp.intellip.language.argument.ArgumentTypeFactory;
import com.asdrucorp.intellip.language.argument.EntityArgument;
import com.asdrucorp.intellip.language.json.JsonLanguageSupport;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.brigadier.StringReader;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class McFunctionLanguageSupportTest {

    private final Languages languages = FallbackGrammar.languages();
    private final LanguageSupport support = languages.functions();

    private TokenKind kindAt(String line, String fragment) {
        int offset = line.indexOf(fragment);
        return support.highlightLine(line).stream()
                .filter(t -> t.start() <= offset && offset < t.end())
                .map(SemanticToken::kind)
                .findFirst()
                .orElse(null);
    }

    @Test
    void highlightsCommandLiteralsAndArguments() {
        String line = "give @p minecraft:diamond_sword 1";
        assertThat(kindAt(line, "give")).isEqualTo(TokenKind.COMMAND);
        assertThat(kindAt(line, "@p")).isEqualTo(TokenKind.SELECTOR);
        assertThat(kindAt(line, "minecraft:diamond_sword")).isEqualTo(TokenKind.RESOURCE_LOCATION);
        assertThat(support.highlightLine(line).getLast().kind()).isEqualTo(TokenKind.NUMBER);
    }

    @Test
    void tokensAreSortedAndDisjoint() {
        List<SemanticToken> tokens = support.highlightLine(
                "execute as @e[type=minecraft:zombie,tag=!boss,scores={kills=1..}] at @s run summon minecraft:pig ~ ~1 ~ {NoAI:1b}");
        for (int i = 1; i < tokens.size(); i++) {
            assertThat(tokens.get(i).start()).isGreaterThanOrEqualTo(tokens.get(i - 1).end());
        }
    }

    @Test
    void runRedirectsToRootSoTheNextWordIsACommand() {
        String line = "execute as @a at @s run say hi";
        assertThat(kindAt(line, "execute")).isEqualTo(TokenKind.COMMAND);
        assertThat(kindAt(line, "as")).isEqualTo(TokenKind.LITERAL);
        assertThat(kindAt(line, "run")).isEqualTo(TokenKind.LITERAL);
        assertThat(kindAt(line, "say")).isEqualTo(TokenKind.COMMAND);
        assertThat(kindAt(line, "hi")).isEqualTo(TokenKind.TEXT);
        assertThat(support.diagnose(line)).isEmpty();
    }

    @Test
    void topLevelRedirectAliasWorks() {
        assertThat(support.diagnose("tp @s ~ ~10 ~")).isEmpty();
    }

    @Test
    void commentsAndMacros() {
        assertThat(kindAt("# hello", "hello")).isEqualTo(TokenKind.COMMENT);
        assertThat(kindAt("$say $(name)", "$(name)")).isEqualTo(TokenKind.MACRO);
        assertThat(support.diagnose("""
                # just a comment
                $tp @s $(x) 0 0

                """)).isEmpty();
    }

    @Test
    void validFunctionHasNoDiagnostics() {
        String text = """
                # tick
                scoreboard objectives add kills playerKillCount
                scoreboard players add @a[scores={kills=1..}] kills 1
                execute if score @s kills matches 10.. run give @s minecraft:diamond 1
                effect give @a minecraft:speed 10 1 true
                setblock ~ ~-1 ~ minecraft:oak_stairs[facing=north] replace
                tellraw @a {"text":"Hello","color":"gold"}
                data merge entity @s {CustomName:'"Bob"'}
                """;
        assertThat(support.diagnose(text)).isEmpty();
    }

    @Test
    void reportsUnknownCommand() {
        List<Diagnostic> diagnostics = support.diagnose("say ok\nfoo bar");
        assertThat(diagnostics).singleElement().satisfies(d -> {
            assertThat(d.line()).isEqualTo(1);
            assertThat(d.message()).contains("Unknown command");
            assertThat(d.start()).isEqualTo("say ok\n".length());
        });
    }

    @Test
    void reportsBadArgumentAtItsPosition() {
        String line = "effect give @s minecraft:speed lots";
        Diagnostic d = support.diagnose(line).getFirst();
        assertThat(line.substring(d.start(), d.end())).isEqualTo("lots");
        assertThat(d.message()).contains("integer");
    }

    @Test
    void reportsIncompleteCommandWithExpectedChildren() {
        Diagnostic d = support.diagnose("scoreboard objectives").getFirst();
        assertThat(d.message()).startsWith("Incomplete command").contains("add");
    }

    @Test
    void reportsLeadingSlash() {
        assertThat(support.diagnose("/say hi").getFirst().message()).contains("'/'");
    }

    @Test
    void reportsMixedCoordinates() {
        assertThat(support.diagnose("execute positioned ^ ~ ^ run say hi").getFirst().message()).contains("mix");
    }

    @Test
    void completesCommandNames() {
        CompletionResult result = support.complete("exe", 3);
        assertThat(result.replaceStart()).isZero();
        assertThat(result.items()).extracting(CompletionItem::label).containsExactly("execute");
        assertThat(result.items().getFirst().kind()).isEqualTo(CompletionItem.Kind.COMMAND);
    }

    @Test
    void completesSelectorsAfterSpace() {
        String text = "say a\ngive ";
        CompletionResult result = support.complete(text, text.length());
        assertThat(result.replaceStart()).isEqualTo(text.length());
        assertThat(result.items()).extracting(CompletionItem::label).contains("@a", "@p", "@s");
        assertThat(result.items().getFirst().detail()).isEqualTo("<targets> entity");
    }

    @Test
    void selectorForManyIsNotASingleEntity() {
        // <destination> takes one entity, so '@a' is <targets> and the line goes on with a location, like in game
        String text = "teleport @a ";
        assertThat(support.complete(text, text.length()).items()).extracting(CompletionItem::label).contains("~ ~ ~", "@s");
        String rotation = "teleport @a ~ ~ ~ ";
        assertThat(support.complete(rotation, rotation.length()).items()).extracting(CompletionItem::label).contains("~ ~");
        assertThat(support.diagnose("teleport @a @s")).isEmpty();
        assertThat(support.diagnose("teleport @a[limit=1]")).isEmpty();
        assertThat(support.diagnose("teleport @s @e[type=pig,limit=1]")).isEmpty();
        assertThat(support.diagnose("teleport @s Steve")).isEmpty();
        assertThat(support.diagnose("teleport @s @e")).isNotEmpty();
        EntityArgument one = EntityArgument.entity(true, false, List.of());
        assertThatThrownBy(() -> one.parse(new StringReader("@e[type=pig]")))
                .hasMessageContaining("Only one entity is allowed");
        EntityArgument players = EntityArgument.entity(false, true, List.of());
        assertThatThrownBy(() -> players.parse(new StringReader("@e"))).hasMessageContaining("Only players");
        assertThatCode(() -> players.parse(new StringReader("@e[type=player]"))).doesNotThrowAnyException();
        assertThatCode(() -> players.parse(new StringReader("@s"))).doesNotThrowAnyException();
        assertThatThrownBy(() -> one.parse(new StringReader("~"))).hasMessageContaining("Invalid name or UUID");
        assertThat(support.diagnose("teleport @a ~ ~ ~ 90 0")).isEmpty();
    }

    @Test
    void completesRegistryEntriesWithoutNamespace() {
        String text = "give @s diam";
        CompletionResult result = support.complete(text, text.length());
        assertThat(result.replaceStart()).isEqualTo("give @s ".length());
        assertThat(result.items()).extracting(CompletionItem::insertText)
                .contains("minecraft:diamond", "minecraft:diamond_sword");
    }

    @Test
    void completesExecuteSubcommandsAfterRedirect() {
        String text = "execute as @a ";
        assertThat(support.complete(text, text.length()).items()).extracting(CompletionItem::label)
                .contains("at", "run", "if", "positioned");
    }

    @Test
    void completesCommandsAfterRun() {
        String text = "execute as @a run ti";
        assertThat(support.complete(text, text.length()).items()).extracting(CompletionItem::label)
                .containsExactly("time");
    }

    @Test
    void completesSelectorOptionsWithFullInsertText() {
        String text = "kill @e[ty";
        CompletionResult result = support.complete(text, text.length());
        assertThat(result.items()).extracting(CompletionItem::label).containsExactly("type=");
        String inserted = text.substring(0, result.replaceStart()) + result.items().getFirst().insertText();
        assertThat(inserted).isEqualTo("kill @e[type=");
    }

    @Test
    void completesEntityTypeInsideSelector() {
        String text = "kill @e[type=zom";
        CompletionResult result = support.complete(text, text.length());
        String inserted = text.substring(0, result.replaceStart()) + result.items().getFirst().insertText();
        assertThat(inserted).isEqualTo("kill @e[type=minecraft:zombie");
    }

    @Test
    void noCompletionInComments() {
        assertThat(support.complete("# gi", 4).items()).isEmpty();
    }

    @Test
    void macroFunctionsTakeTheirArgumentsInline() {
        assertThat(support.diagnose("function demo:macro {id: 1, name: \"a b\"}\n"
                + "execute as @a run function demo:macro {ids: [1, 2], text: '{\"a\": 1}'}")).isEmpty();
        String line = "function demo:macro ";
        assertThat(support.complete(line, line.length()).items()).extracting(CompletionItem::label).contains("{");
    }

    @Test
    void snbtSyntaxErrorsAreReportedWhereTheyAre() {
        String line = "summon minecraft:pig ~ ~ ~ {NoAI:}";
        var diagnostics = support.diagnose(line);
        assertThat(diagnostics).hasSize(1);
        assertThat(diagnostics.getFirst().start()).isEqualTo(line.indexOf('}'));
        assertThat(support.diagnose("summon minecraft:pig ~ ~ ~ {NoAI:1b,Tags:[\"a\"]}")).isEmpty();
    }

    @Test
    void unknownParsersFallBackInsteadOfFailing() {
        JsonObject tree = JsonParser.parseString("""
                {"type":"root","children":{"future":{"type":"literal","children":{
                  "x":{"type":"argument","parser":"minecraft:brand_new_parser","executable":true}}}}}
                """).getAsJsonObject();
        CommandGrammar grammar = new CommandTreeLoader(
                new ArgumentTypeFactory(GameKnowledge.EMPTY)).load(tree, "test");
        assertThat(grammar.unknownParsers()).containsExactly("minecraft:brand_new_parser");
        assertThat(new Languages(grammar, GameKnowledge.EMPTY).functions().diagnose("future {a:[1,2]}")).isEmpty();
    }

    @Test
    void forFilePicksTheLanguageOfTheFile() {
        assertThat(languages.forFile(null)).isSameAs(support);
        // A function file gets a copy that knows its id (the scope of its macro parameters).
        assertThat(languages.forFile("C:\\p\\data\\demo\\function\\tick.mcfunction"))
                .isInstanceOf(McFunctionLanguageSupport.class).isNotSameAs(support);
        // A function outside a data pack has no id.
        assertThat(languages.forFile("/p/b.mcfunction")).isSameAs(support);
        assertThat(languages.forFile("C:\\p\\data\\demo\\loot_table\\a.json"))
                .isInstanceOf(JsonLanguageSupport.class);
        assertThat(languages.forFile("/p/pack.mcmeta"))
                .isInstanceOf(JsonLanguageSupport.class);
        assertThat(languages.forFile("/p/README.md")).isInstanceOf(PlainTextLanguageSupport.class);
        assertThat(languages.forFile("/p/README.md").diagnose("say hi\nnot a command")).isEmpty();
    }

    @Test
    void projectFilesReachEveryLanguage() {
        Languages project = languages.withDataPackFiles(List.of("demo/function/init.mcfunction"));
        LanguageSupport tag = project.forFile("/p/data/demo/tags/function/load.json");
        String text = "{\"values\": [\"\"]}";

        assertThat(tag.complete(text, text.indexOf("\"]")).items()).extracting(CompletionItem::label)
                .containsExactly("demo:init");
        assertThat(project.forFile("/p/data/demo/function/x.mcfunction").complete("function demo:", 14).items())
                .extracting(CompletionItem::insertText).containsExactly("demo:init");
    }

    @Test
    void unchangedProjectDataKeepsTheSameLanguages() {
        assertThat(languages.withDataPackFiles(List.of()).withResourcePackFiles(List.of())).isSameAs(languages);
        assertThat(languages.game().description()).isEqualTo("fallback");
    }
}
