package com.asdrucorp.intellip.language;

import com.asdrucorp.intellip.language.argument.ArgumentTypeFactory;
import com.asdrucorp.intellip.language.json.JsonSchemaBuilder;
import com.asdrucorp.intellip.language.symbol.ProjectSymbols;
import com.asdrucorp.intellip.language.symbol.SymbolKey;
import com.asdrucorp.intellip.language.symbol.SymbolKind;
import com.asdrucorp.intellip.language.symbol.SymbolUse;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Names the world holds that no data pack file declares (teams, boss bars, stopwatches, random sequences, attribute
 * modifiers, jigsaw names), time markers (timelines define them) and sound events, which resource packs' {@code sounds.json} files define: collected from
 * the grammar, completed and linked. The grammar is a cut of 26.3's {@code commands.json}, in the report's format.
 */
class WorldNamesTest {

    private static final String COMMANDS = """
            {"type": "root", "children": {
              "team": {"type": "literal", "children": {
                "add": {"type": "literal", "children": {
                  "team": {"type": "argument", "parser": "brigadier:string", "properties": {"type": "word"}, "executable": true}}},
                "join": {"type": "literal", "children": {
                  "team": {"type": "argument", "parser": "minecraft:team", "executable": true}}},
                "remove": {"type": "literal", "children": {
                  "team": {"type": "argument", "parser": "minecraft:team", "executable": true}}}}},
              "bossbar": {"type": "literal", "children": {
                "add": {"type": "literal", "children": {
                  "id": {"type": "argument", "parser": "minecraft:resource_location", "children": {
                    "name": {"type": "argument", "parser": "minecraft:component", "executable": true}}}}},
                "remove": {"type": "literal", "children": {
                  "id": {"type": "argument", "parser": "minecraft:resource_location", "executable": true}}}}},
              "stopwatch": {"type": "literal", "children": {
                "create": {"type": "literal", "children": {
                  "id": {"type": "argument", "parser": "minecraft:resource_location", "executable": true}}},
                "query": {"type": "literal", "children": {
                  "id": {"type": "argument", "parser": "minecraft:resource_location", "executable": true}}}}},
              "random": {"type": "literal", "children": {
                "reset": {"type": "literal", "children": {
                  "sequence": {"type": "argument", "parser": "minecraft:resource_location", "executable": true}}},
                "roll": {"type": "literal", "children": {
                  "range": {"type": "argument", "parser": "minecraft:int_range", "executable": true, "children": {
                    "sequence": {"type": "argument", "parser": "minecraft:resource_location", "executable": true}}}}}}},
              "attribute": {"type": "literal", "children": {
                "target": {"type": "argument", "parser": "minecraft:entity", "properties": {"type": "entities", "amount": "single"}, "children": {
                  "attribute": {"type": "argument", "parser": "minecraft:resource", "properties": {"registry": "minecraft:attribute"}, "children": {
                    "modifier": {"type": "literal", "children": {
                      "add": {"type": "literal", "children": {
                        "id": {"type": "argument", "parser": "minecraft:resource_location", "children": {
                          "value": {"type": "argument", "parser": "brigadier:double", "executable": true}}}}},
                      "remove": {"type": "literal", "children": {
                        "id": {"type": "argument", "parser": "minecraft:resource_location", "executable": true}}}}}}}}}}},
              "place": {"type": "literal", "children": {
                "jigsaw": {"type": "literal", "children": {
                  "pool": {"type": "argument", "parser": "minecraft:resource_key", "properties": {"registry": "minecraft:worldgen/template_pool"}, "children": {
                    "target": {"type": "argument", "parser": "minecraft:resource_location", "executable": true}}}}}}},
              "time": {"type": "literal", "children": {
                "set": {"type": "literal", "children": {
                  "timemarker": {"type": "argument", "parser": "minecraft:resource_location", "executable": true}}}}},
              "playsound": {"type": "literal", "children": {
                "sound": {"type": "argument", "parser": "minecraft:resource_location", "executable": true}}},
              "stopsound": {"type": "literal", "children": {
                "targets": {"type": "argument", "parser": "minecraft:entity", "properties": {"type": "players", "amount": "multiple"}, "children": {
                  "master": {"type": "literal", "children": {
                    "sound": {"type": "argument", "parser": "minecraft:resource_location", "executable": true}}}}}}},
              "kill": {"type": "literal", "children": {
                "targets": {"type": "argument", "parser": "minecraft:entity", "properties": {"type": "entities", "amount": "multiple"}, "executable": true}}},
              "execute": {"type": "literal", "children": {
                "if": {"type": "literal", "children": {
                  "stopwatch": {"type": "literal", "children": {
                    "id": {"type": "argument", "parser": "minecraft:resource_location", "executable": true, "redirect": ["execute"]}}}}},
                "run": {"type": "literal"}}}
            }}
            """;
    private static final String REGISTRIES = """
            {"minecraft:sound_event": {"entries": {"minecraft:entity.pig.ambient": {}, "minecraft:entity.pig.death": {}}},
             "minecraft:attribute": {"entries": {"minecraft:scale": {}}}}
            """;

    private static final String LOAD = """
            team add red
            bossbar add my_pack:timer {"text":"Time"}
            stopwatch create my_pack:round
            attribute @s minecraft:scale modifier add my_pack:big 1
            """;
    private static final String TICK = """
            team join blue
            kill @e[team=red]
            execute if stopwatch my_pack:round run bossbar remove my_pack:timer
            random roll 1..6 my_pack:dice
            place jigsaw minecraft:village/start my_pack:door
            playsound my_pack:ui.click
            """;
    private static final String SOUNDS = """
            {
              "ui.click": {"sounds": ["my_pack:ui/click"]},
              "minecraft:entity.pig.ambient": {"replace": true, "sounds": ["my_pack:oink"]}
            }
            """;

    private static final String LAYOUT = """
            {"others": {"function": {"elements": true, "format": "mcfunction", "stable": true, "tags": true}},
             "registries": {"minecraft:timeline": {"elements": true, "stable": true, "tags": true}}}
            """;
    /** A vanilla timeline: its markers are the game's own. */
    private static final String VANILLA_DAY = """
            {"clock": "minecraft:overworld", "time_markers": {"minecraft:noon": {"ticks": 6000}, "minecraft:night": 13000}}
            """;
    private static final String TIMELINE = """
            {
              "clock": "minecraft:overworld",
              "time_markers": {"my_pack:dusk": 12000, "dawn": 0}
            }
            """;

    private final Languages base = languages();

    private static Languages languages() {
        DataPackLayout layout = DataPackLayout.fromReport(JsonParser.parseString(LAYOUT).getAsJsonObject());
        DataResources resources = new DataResources(layout, DataPackContents.EMPTY);
        JsonSchemaBuilder builder = new JsonSchemaBuilder(layout);
        builder.add("minecraft/timeline/day.json", JsonParser.parseString(VANILLA_DAY));
        return new Languages(grammar(), GameKnowledge.EMPTY.withRegistries(registries()).withResources(resources)
                .withSchema(builder.build(registries(), resources)));
    }

    private static RegistryData registries() {
        return RegistryData.fromReport(JsonParser.parseString(REGISTRIES).getAsJsonObject());
    }

    private static CommandGrammar grammar() {
        return new CommandTreeLoader(new ArgumentTypeFactory(GameKnowledge.EMPTY.withRegistries(registries())))
                .load(JsonParser.parseString(COMMANDS).getAsJsonObject(), "world names");
    }

    private LanguageSupport function(Languages languages, String id) {
        return languages.forFile("datapack/data/my_pack/function/" + id + ".mcfunction");
    }

    private LanguageSupport timeline(Languages languages) {
        return languages.forFile("datapack/data/my_pack/timeline/days.json");
    }

    private LanguageSupport sounds(Languages languages) {
        return languages.forFile("resourcepack/assets/my_pack/sounds.json");
    }

    private ProjectSymbols project() {
        List<SymbolUse> all = new ArrayList<>();
        all.addAll(function(base, "load").symbols(LOAD));
        all.addAll(function(base, "tick").symbols(TICK));
        all.addAll(sounds(base).symbols(SOUNDS));
        all.addAll(timeline(base).symbols(TIMELINE));
        return ProjectSymbols.of(all);
    }

    private static List<String> inserts(LanguageSupport support, String line) {
        return support.complete(line, line.length()).items().stream().map(CompletionItem::insertText).toList();
    }

    @Test
    void namesAreCollectedWithTheirDefinitions() {
        ProjectSymbols project = project();
        assertThat(project.names(SymbolKind.TEAM)).containsExactly("blue", "red");
        assertThat(project.isDefined(SymbolKind.TEAM, "red")).isTrue();
        assertThat(project.isDefined(SymbolKind.TEAM, "blue")).isFalse();
        assertThat(project.names(SymbolKind.BOSSBAR)).containsExactly("my_pack:timer");
        assertThat(project.isDefined(SymbolKind.BOSSBAR, "my_pack:timer")).isTrue();
        assertThat(project.names(SymbolKind.STOPWATCH)).containsExactly("my_pack:round");
        assertThat(project.isDefined(SymbolKind.STOPWATCH, "my_pack:round")).isTrue();
        assertThat(project.names(SymbolKind.ATTRIBUTE_MODIFIER)).containsExactly("my_pack:big");
        assertThat(project.names(SymbolKind.RANDOM_SEQUENCE)).containsExactly("my_pack:dice");
        assertThat(project.names(SymbolKind.JIGSAW)).containsExactly("my_pack:door");
        // a sounds.json defines its keys, in its own namespace unless they name one
        assertThat(project.names(SymbolKind.SOUND))
                .containsExactly("minecraft:entity.pig.ambient", "my_pack:ui.click");
        assertThat(project.isDefined(SymbolKind.SOUND, "my_pack:ui.click")).isTrue();
    }

    @Test
    void completesTheProjectsNames() {
        LanguageSupport support = base.withSymbols(project()).functions();
        assertThat(inserts(support, "team join ")).containsExactly("blue", "red");
        // creating one twice fails: only names used but never created
        assertThat(inserts(support, "team add ")).containsExactly("blue");
        assertThat(inserts(support, "kill @e[team=")).containsExactly("blue", "red");
        assertThat(inserts(support, "bossbar remove ")).containsExactly("my_pack:timer");
        assertThat(inserts(support, "bossbar add ")).isEmpty();
        assertThat(inserts(support, "execute if stopwatch ")).containsExactly("my_pack:round");
        assertThat(inserts(support, "stopwatch query ")).containsExactly("my_pack:round");
        assertThat(inserts(support, "random reset ")).containsExactly("my_pack:dice");
        assertThat(inserts(support, "attribute @s minecraft:scale modifier remove ")).containsExactly("my_pack:big");
        assertThat(inserts(support, "place jigsaw minecraft:village/start ")).containsExactly("my_pack:door");
    }

    @Test
    void soundEventsCompleteFromTheGameAndTheProject() {
        LanguageSupport support = base.withSymbols(project()).functions();
        assertThat(inserts(support, "playsound ")).containsExactlyInAnyOrder(
                "minecraft:entity.pig.ambient", "minecraft:entity.pig.death", "my_pack:ui.click");
        assertThat(inserts(support, "stopsound @a master my_pack:")).containsExactly("my_pack:ui.click");
        // before the project is indexed, the game's own
        assertThat(inserts(base.functions(), "playsound ")).containsExactly(
                "minecraft:entity.pig.ambient", "minecraft:entity.pig.death");
        // any id is taken: resource packs add events
        assertThat(base.functions().diagnose("playsound other:thing")).isEmpty();
    }

    @Test
    void namesAndSoundEventsAreLinks() {
        LanguageSupport tick = function(base.withSymbols(project()), "tick");
        DocumentLink sound = tick.linkAt(TICK, TICK.indexOf("my_pack:ui.click") + 2).orElseThrow();
        assertThat(sound.symbol()).contains(SymbolKey.of(SymbolKind.SOUND, "my_pack:ui.click"));
        assertThat(sound.isDefinition()).isFalse();
        assertThat(tick.linkAt(TICK, TICK.indexOf("team=red") + 6).orElseThrow().symbol())
                .contains(SymbolKey.of(SymbolKind.TEAM, "red"));
        assertThat(tick.linkAt(TICK, TICK.indexOf("my_pack:timer") + 2).orElseThrow().symbol())
                .contains(SymbolKey.of(SymbolKind.BOSSBAR, "my_pack:timer"));

        // the key in sounds.json is the definition ctrl+click finds
        LanguageSupport sounds = sounds(base);
        DocumentLink definition = sounds.linkAt(SOUNDS, SOUNDS.indexOf("ui.click") + 1).orElseThrow();
        assertThat(definition.symbol()).contains(SymbolKey.of(SymbolKind.SOUND, "my_pack:ui.click"));
        assertThat(definition.isDefinition()).isTrue();
        assertThat(SOUNDS.substring(definition.start(), definition.end())).isEqualTo("ui.click");
        // other JSON files define no sound events
        assertThat(base.forFile("resourcepack/assets/my_pack/lang/en_us.json").symbols(SOUNDS)).isEmpty();
    }

    @Test
    void timeMarkersCompleteFromVanillaAndProjectTimelines() {
        ProjectSymbols project = project();
        // a marker without namespace is minecraft's, as the game reads the key as an id
        assertThat(project.names(SymbolKind.TIME_MARKER)).containsExactly("minecraft:dawn", "my_pack:dusk");
        assertThat(inserts(base.withSymbols(project).functions(), "time set ")).containsExactlyInAnyOrder(
                "minecraft:dawn", "minecraft:night", "minecraft:noon", "my_pack:dusk");
        assertThat(inserts(base.functions(), "time set ")).containsExactlyInAnyOrder("minecraft:night", "minecraft:noon");

        LanguageSupport timeline = timeline(base);
        DocumentLink definition = timeline.linkAt(TIMELINE, TIMELINE.indexOf("my_pack:dusk") + 1).orElseThrow();
        assertThat(definition.symbol()).contains(SymbolKey.of(SymbolKind.TIME_MARKER, "my_pack:dusk"));
        assertThat(definition.isDefinition()).isTrue();
    }
}
