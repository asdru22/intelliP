package com.asdrucorp.intellip.language;

import com.asdrucorp.intellip.language.nbt.NbtType;
import com.asdrucorp.intellip.language.symbol.ProjectSymbols;
import com.asdrucorp.intellip.language.symbol.SymbolIndex;
import com.asdrucorp.intellip.language.symbol.SymbolKey;
import com.asdrucorp.intellip.language.symbol.SymbolKind;
import com.asdrucorp.intellip.language.symbol.SymbolUse;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** Objectives, tags, storages and macro parameters across the project's functions. */
class ProjectSymbolsTest {

    private static final String LOAD = """
            scoreboard objectives add kills dummy
            tag @s add boss
            data merge storage my_pack:state {phase: 1, players: {count: 0}}
            data modify storage my_pack:state round set value {number: 3, items: [{id: "a"}]}
            """;
    private static final String SPAWN = """
            $summon $(entity) ~ ~ ~
            $say $(entity) at $(x)
            """;
    private static final String TICK = """
            scoreboard players add @a[tag=boss,scores={kills=1..,deaths=..3}] kills 1
            tag @e[tag=!boss] remove minion
            data get storage my_pack:state players.count
            function my_pack:spawn {entity: "zombie", x: 1}
            """;

    private final Languages base = FallbackGrammar.languages();

    private LanguageSupport function(String id) {
        return function(base, id);
    }

    private static LanguageSupport function(Languages languages, String id) {
        return languages.forFile("datapack/data/my_pack/function/" + id + ".mcfunction");
    }

    private ProjectSymbols project() {
        List<SymbolUse> all = new ArrayList<>();
        all.addAll(function("load").symbols(LOAD));
        all.addAll(function("spawn").symbols(SPAWN));
        all.addAll(function("tick").symbols(TICK));
        return ProjectSymbols.of(all);
    }

    private static List<String> names(List<SymbolUse> uses, SymbolKind kind) {
        return uses.stream().filter(use -> use.key().kind() == kind).map(use -> use.key().name()).toList();
    }

    @Test
    void objectivesFromTheGrammarAndSelectors() {
        List<SymbolUse> uses = function("tick").symbols(TICK);
        assertThat(names(uses, SymbolKind.OBJECTIVE)).containsExactly("kills", "deaths", "kills");
        assertThat(function("load").symbols(LOAD)).filteredOn(use -> use.key().kind() == SymbolKind.OBJECTIVE)
                .singleElement().satisfies(use -> {
                    assertThat(use.definition()).isTrue();
                    assertThat(LOAD.substring(use.start(), use.end())).isEqualTo("kills");
                });
    }

    @Test
    void tagsFromTheTagCommandAndSelectors() {
        List<SymbolUse> uses = function("tick").symbols(TICK);
        assertThat(names(uses, SymbolKind.TAG)).containsExactly("boss", "boss", "minion");
        assertThat(uses).filteredOn(use -> use.key().kind() == SymbolKind.TAG).noneMatch(SymbolUse::definition);
        assertThat(project().isDefined(SymbolKind.TAG, "boss")).isTrue();
        assertThat(project().isDefined(SymbolKind.TAG, "minion")).isFalse();
    }

    @Test
    void tagsInSummonedNbtAreDefinitions() {
        String text = "summon zombie ~ ~ ~ {Tags:[\"guard\", elite], Passengers:[{id:\"bat\", Tags:[\"rider\"]}]}";
        List<SymbolUse> uses = base.functions().symbols(text);
        assertThat(uses).filteredOn(use -> use.key().kind() == SymbolKind.TAG)
                .allMatch(SymbolUse::definition)
                .extracting(use -> text.substring(use.start(), use.end()))
                .containsExactly("guard", "elite", "rider");
    }

    @Test
    void storagesAndTheirPaths() {
        ProjectSymbols symbols = project();
        assertThat(symbols.storages()).containsExactly("my_pack:state");
        assertThat(symbols.isDefined(SymbolKind.STORAGE, "my_pack:state")).isTrue();
        assertThat(symbols.storagePaths("my_pack:state")).contains("phase", "players", "players.count", "round",
                "round.number", "round.items", "round.items[].id");
        NbtType.Compound state = symbols.storageType("my_pack:state");
        assertThat(state.fields()).containsKeys("phase", "players", "round");
        assertThat(state.field("round")).isInstanceOf(NbtType.Compound.class);
    }

    @Test
    void macroParametersAreScopedToTheirFunction() {
        ProjectSymbols symbols = project();
        assertThat(symbols.macroParameters("my_pack:spawn")).containsExactly("entity", "x");
        assertThat(function("tick").symbols(TICK)).filteredOn(use -> use.key().kind() == SymbolKind.MACRO)
                .extracting(SymbolUse::key).containsExactly(
                        new SymbolKey(SymbolKind.MACRO, "my_pack:spawn", "entity"),
                        new SymbolKey(SymbolKind.MACRO, "my_pack:spawn", "x"));
        // without a function file, a macro line's parameters have nowhere to belong
        assertThat(base.functions().symbols(SPAWN)).isEmpty();
    }

    private List<String> inserts(LanguageSupport support, String text) {
        return support.complete(text, text.length()).items().stream().map(CompletionItem::insertText).toList();
    }

    @Test
    void completesTheProjectsNames() {
        LanguageSupport support = base.withSymbols(project()).functions();
        assertThat(inserts(support, "scoreboard players set @s ")).containsExactly("deaths", "kills");
        assertThat(inserts(support, "scoreboard players set @s k")).containsExactly("kills");
        assertThat(inserts(support, "scoreboard players get @s ")).contains("kills", "deaths");
        // a new objective: only those used but never created
        assertThat(inserts(support, "scoreboard objectives add ")).containsExactly("deaths");
        assertThat(inserts(support, "tag @s remove ")).containsExactly("boss", "minion");
        assertThat(inserts(support, "kill @e[tag=")).containsExactly("boss", "minion");
        assertThat(inserts(support, "kill @e[tag=!m")).containsExactly("minion");
        assertThat(inserts(support, "kill @e[scores={kills=1,")).containsExactly("deaths", "kills");
        assertThat(inserts(support, "data get storage ")).containsExactly("my_pack:state");
    }

    @Test
    void completesStoragePathsAndValues() {
        LanguageSupport support = base.withSymbols(project()).functions();
        assertThat(inserts(support, "data get storage my_pack:state ")).containsExactly("phase", "players", "round");
        assertThat(inserts(support, "data get storage my_pack:state players.")).containsExactly("count");
        assertThat(inserts(support, "data get storage my_pack:state round.items[0].")).containsExactly("id");
        assertThat(inserts(support, "data merge storage my_pack:state {ph")).contains("phase");
        assertThat(inserts(support, "data modify storage my_pack:state round set value {")).contains("number", "items");
    }

    @Test
    void completesMacroArguments() {
        LanguageSupport support = base.withSymbols(project()).functions();
        assertThat(inserts(support, "function my_pack:spawn {")).containsExactly("entity", "x");
        assertThat(inserts(support, "function my_pack:spawn {entity: \"cow\", ")).containsExactly("x");
        assertThat(inserts(support, "function my_pack:other {")).isEmpty();
    }

    @Test
    void objectiveNeverCreatedIsAWeakWarning() {
        LanguageSupport support = function(base.withSymbols(project()), "tick");
        List<Diagnostic> diagnostics = support.diagnose(TICK);
        assertThat(diagnostics).singleElement().satisfies(diagnostic -> {
            assertThat(diagnostic.severity()).isEqualTo(Diagnostic.Severity.WEAK_WARNING);
            assertThat(TICK.substring(diagnostic.start(), diagnostic.end())).isEqualTo("deaths");
        });
        // before the project is indexed nothing is known, so nothing is flagged
        assertThat(function("tick").diagnose(TICK)).isEmpty();
    }

    @Test
    void missingFunctionIsAnError() {
        Languages indexed = base.withSymbols(project()).withDataPackFiles(List.of(
                "my_pack/function/tick.mcfunction", "my_pack/function/spawn.mcfunction"));
        LanguageSupport support = function(indexed, "load");
        String text = "function my_pack:spawn\nfunction my_pack:nope\nfunction minecraft:nope\n$function my_pack:$(x)\n";

        assertThat(support.diagnose(text)).singleElement().satisfies(diagnostic -> {
            assertThat(diagnostic.severity()).isEqualTo(Diagnostic.Severity.ERROR);
            assertThat(diagnostic.line()).isEqualTo(1);
            assertThat(text.substring(diagnostic.start(), diagnostic.end())).isEqualTo("my_pack:nope");
        });
        // creating the file clears it
        assertThat(function(indexed.withDataPackFiles(List.of("my_pack/function/nope.mcfunction",
                "my_pack/function/spawn.mcfunction")), "load").diagnose(text)).isEmpty();
        // before the project is indexed nothing is known, so nothing is flagged
        assertThat(function(base.withDataPackFiles(List.of("my_pack/function/tick.mcfunction")), "load")
                .diagnose(text)).isEmpty();
    }

    @Test
    void symbolsAreLinks() {
        LanguageSupport support = function(base.withSymbols(project()), "tick");
        int kills = TICK.indexOf("kills 1");
        DocumentLink link = support.linkAt(TICK, kills + 1).orElseThrow();
        assertThat(link.root()).isEqualTo(DocumentLink.Root.SYMBOL);
        assertThat(link.symbol()).contains(SymbolKey.of(SymbolKind.OBJECTIVE, "kills"));
        assertThat(link.isDefinition()).isFalse();
        assertThat(TICK.substring(link.start(), link.end())).isEqualTo("kills");

        int add = LOAD.indexOf("kills");
        assertThat(function("load").linkAt(LOAD, add).orElseThrow().isDefinition()).isTrue();
        assertThat(function("spawn").linkAt(SPAWN, SPAWN.indexOf("entity")).orElseThrow().symbol())
                .contains(new SymbolKey(SymbolKind.MACRO, "my_pack:spawn", "entity"));
    }

    @Test
    void indexFindsDefinitionsAndUsages() {
        Path load = Path.of("load.mcfunction");
        Path tick = Path.of("tick.mcfunction");
        SymbolIndex index = SymbolIndex.EMPTY
                .with(load, SymbolIndex.occurrences(load, LOAD, function("load").symbols(LOAD)))
                .with(tick, SymbolIndex.occurrences(tick, TICK, function("tick").symbols(TICK)));
        SymbolKey kills = SymbolKey.of(SymbolKind.OBJECTIVE, "kills");
        assertThat(index.definitions(kills)).singleElement().satisfies(occurrence -> {
            assertThat(occurrence.file()).isEqualTo(load);
            assertThat(occurrence.line()).isZero();
            assertThat(occurrence.lineText().substring(occurrence.start(), occurrence.end())).isEqualTo("kills");
        });
        assertThat(index.usages(kills)).hasSize(3).extracting(SymbolIndex.Occurrence::line).containsExactly(0, 0, 0);
        assertThat(index.summary()).isEqualTo(ProjectSymbols.of(List.copyOf(new ArrayList<>() {{
            addAll(function("load").symbols(LOAD));
            addAll(function("tick").symbols(TICK));
        }})));
        assertThat(index.without(load).definitions(kills)).isEmpty();
    }
}
