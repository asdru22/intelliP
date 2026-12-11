package com.asdrucorp.intellip.language;

import com.asdrucorp.intellip.language.argument.ArgumentTypeFactory;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Commands naming resource pack files ({@code waypoint modify … style set <style>}, {@code posteffect add <targets>
 * <posteffect>}): plain {@code resource_location}s the game names no registry for, completed and linked from the
 * project's resource packs, then the client jar. The grammar is a cut of 26.4's {@code commands.json}.
 */
class ResourcePackIdsTest {

    private static final String COMMANDS = """
            {"type": "root", "children": {
              "waypoint": {"type": "literal", "children": {
                "modify": {"type": "literal", "children": {
                  "waypoint": {"type": "argument", "parser": "minecraft:entity", "properties": {"type": "entities", "amount": "single"}, "children": {
                    "style": {"type": "literal", "children": {
                      "set": {"type": "literal", "children": {
                        "style": {"type": "argument", "parser": "minecraft:resource_location", "executable": true}}}}}}}}}}},
              "posteffect": {"type": "literal", "children": {
                "add": {"type": "literal", "children": {
                  "targets": {"type": "argument", "parser": "minecraft:entity", "properties": {"type": "players", "amount": "multiple"}, "children": {
                    "posteffect": {"type": "argument", "parser": "minecraft:resource_location", "executable": true}}}}}}}
            }}
            """;

    private static final DataPackContents VANILLA_ASSETS = DataPackContents.of(List.of(
            "minecraft/waypoint_style/bowtie.json", "minecraft/post_effect/creeper.json"));

    private final Languages languages = new Languages(grammar(), GameKnowledge.EMPTY.withVanillaAssets(VANILLA_ASSETS))
            .withResourcePackFiles(List.of("demo/waypoint_style/star.json", "demo/post_effect/blur.json"));
    private final LanguageSupport support = languages.functions();

    private static CommandGrammar grammar() {
        return new CommandTreeLoader(new ArgumentTypeFactory(GameKnowledge.EMPTY))
                .load(JsonParser.parseString(COMMANDS).getAsJsonObject(), "resource pack ids");
    }

    private List<String> completions(String line) {
        return support.complete(line, line.length()).items().stream().map(CompletionItem::insertText).toList();
    }

    @Test
    void waypointStylesCompleteFromTheProjectAndTheClientJar() {
        assertThat(completions("waypoint modify @s style set "))
                .contains("demo:star", "minecraft:bowtie")
                .doesNotContain("demo:blur", "minecraft:creeper");
    }

    @Test
    void postEffectsCompleteFromTheProjectAndTheClientJar() {
        assertThat(completions("posteffect add @a ")).contains("demo:blur", "minecraft:creeper")
                .doesNotContain("demo:star");
    }

    @Test
    void idsLinkToTheResourcePackFile() {
        String own = "posteffect add @a demo:blur";
        String vanilla = "waypoint modify @s style set bowtie";

        DocumentLink link = support.linkAt(own, own.indexOf("blur")).orElseThrow();
        assertThat(link.root()).isEqualTo(DocumentLink.Root.ASSETS);
        assertThat(link.path()).isEqualTo("demo/post_effect/blur.json");
        assertThat(link.start()).isEqualTo(own.indexOf("demo:"));
        assertThat(support.linkAt(vanilla, vanilla.indexOf("bowtie")).map(DocumentLink::path))
                .contains("minecraft/waypoint_style/bowtie.json");
    }

    @Test
    void unknownIdsAreNeitherErrorsNorLinks() {
        String line = "posteffect add @a demo:missing";

        assertThat(support.linkAt(line, line.indexOf("missing"))).isEmpty();
        assertThat(support.diagnose(line)).isEmpty();
    }
}
