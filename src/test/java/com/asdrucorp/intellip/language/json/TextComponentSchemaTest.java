package com.asdrucorp.intellip.language.json;

import com.asdrucorp.intellip.language.GameKnowledge;

import static java.util.Objects.requireNonNull;
import com.asdrucorp.intellip.language.CompletionItem;
import com.asdrucorp.intellip.language.Diagnostic;
import com.asdrucorp.intellip.language.FallbackGrammar;
import com.asdrucorp.intellip.language.Languages;
import com.asdrucorp.intellip.language.component.ComponentFixtures;
import com.asdrucorp.intellip.language.component.ComponentInfo;
import com.asdrucorp.intellip.language.DocumentLink;
import com.asdrucorp.intellip.language.LanguageSupport;
import com.asdrucorp.intellip.language.symbol.ProjectSymbols;
import com.asdrucorp.intellip.language.symbol.SymbolKey;
import com.asdrucorp.intellip.language.symbol.SymbolKind;
import com.asdrucorp.intellip.language.symbol.SymbolUse;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.io.StringReader;
import java.io.StringWriter;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Text components in JSON files: wherever a codec reads one ({@link CodecType#TEXT}), the position knows every key and
 * action the game's text codec reads, not only the ones vanilla files use ({@code title} of an advancement only ever has
 * {@code translate}).
 */
class TextComponentSchemaTest {

    private static final String ADVANCEMENT = "/p/data/demo/advancement/quest.json";

    private static CodecType.Record record(String name, Map<String, CodecType> fields) {
        CodecType.Record record = new CodecType.Record(name);
        record.fields().putAll(fields);
        record.optional().addAll(fields.keySet());
        return record;
    }

    private static final CodecType.Record DISPLAY = record("display", Map.of(
            "title", CodecType.TEXT, "description", CodecType.TEXT,
            "frame", CodecType.Plain.names(List.of("task", "goal", "challenge"))));

    private static final CodecType.Record ADVANCEMENT_CODEC = record("advancement", Map.of(
            "parent", new CodecType.Plain(Shape.STRING, true),
            "display", DISPLAY,
            "criteria", new CodecType.MapOf(CodecType.UNKNOWN)));

    private static JsonSchema schema() {
        JsonSchemaBuilder builder = new JsonSchemaBuilder(FallbackGrammar.layout());
        VanillaSample.FILES.forEach((path, json) -> builder.add(path, JsonParser.parseString(json)));
        builder.addCodecs(List.of(DISPLAY, ADVANCEMENT_CODEC), Map.of("minecraft:advancement", ADVANCEMENT_CODEC));
        ComponentInfo.JsonCodecs text = ComponentFixtures.info().jsonCodecs();
        builder.addTextComponents(requireNonNull(text).text(), text.variants());
        return builder.build(VanillaSample.REGISTRIES, VanillaSample.RESOURCES);
    }

    private final JsonSchema schema = schema();
    private final JsonLanguageSupport support = (JsonLanguageSupport) new Languages(
            FallbackGrammar.grammar(), GameKnowledge.EMPTY.withRegistries(VanillaSample.REGISTRIES).withSchema(schema)
                    .withResources(VanillaSample.RESOURCES))
            .forFile(ADVANCEMENT);

    private List<String> labels(String text) {
        int caret = text.indexOf('|');
        return support.complete(text.replace("|", ""), caret).items().stream().map(CompletionItem::label).toList();
    }

    private static final String TITLE = "{\"criteria\": {}, \"display\": {\"title\": ";

    @Test
    void aComponentOffersEveryKeyTheCodecReads() {
        assertThat(labels(TITLE + "{\"|\"}}}")).contains("translate", "text", "score", "extra", "color", "bold",
                "click_event", "hover_event", "type");
        // a position vanilla never wrote
        assertThat(labels("{\"criteria\": {}, \"display\": {\"description\": {\"|\"}}}")).contains("text", "color");
    }

    @Test
    void theKeysWrittenPickTheKindOfContent() {
        assertThat(labels(TITLE + "{\"translate\": \"a\", \"|\"}}}")).contains("with", "fallback", "color")
                .doesNotContain("score", "nbt");
        assertThat(labels(TITLE + "{\"type\": \"score\", \"|\"}}}")).contains("score", "color").doesNotContain("with");
    }

    @Test
    void contentTypesAndEventActionsAreNames() {
        assertThat(labels(TITLE + "{\"type\": \"|\"}}}")).contains("text", "translatable", "score", "nbt", "object");
        assertThat(labels(TITLE + "{\"text\": \"a\", \"click_event\": {\"action\": \"|\"}}}}"))
                .containsExactlyInAnyOrder("open_url", "run_command", "show_dialog", "custom");
    }

    @Test
    void anEventOffersTheFieldsOfItsAction() {
        assertThat(labels(TITLE + "{\"text\": \"a\", \"click_event\": {\"action\": \"run_command\", \"|\"}}}}"))
                .contains("command");
        assertThat(labels(TITLE + "{\"text\": \"a\", \"hover_event\": {\"action\": \"show_item\", \"id\": \"|\"}}}}"))
                .contains("minecraft:diamond");
    }

    @Test
    void nestedComponentsCompleteToo() {
        assertThat(labels(TITLE + "{\"text\": \"a\", \"extra\": [{\"|\"}]}}}")).contains("text", "color");
        assertThat(labels(TITLE + "{\"text\": \"a\", \"hover_event\": {\"action\": \"show_text\", \"value\": {\"|\"}}}}}"))
                .contains("text", "color");
    }

    @Test
    void validComponentsGiveNoWarning() {
        for (String text : List.of(
                TITLE + "{\"translate\": \"a\", \"with\": [\"x\", {\"text\": \"y\", \"bold\": true}]}}}",
                TITLE + "{\"text\": \"a\", \"click_event\": {\"action\": \"run_command\", \"command\": \"/say\"}}}}",
                TITLE + "[\"\", {\"text\": \"a\", \"color\": \"red\"}]}}")) {
            assertThat(support.diagnose(text)).as(text).isEmpty();
        }
    }

    @Test
    void anUnknownActionWarns() {
        List<Diagnostic> problems = support.diagnose(
                TITLE + "{\"text\": \"a\", \"click_event\": {\"action\": \"run_comand\", \"command\": \"/say\"}}}}");
        assertThat(problems).anyMatch(problem -> problem.message().contains("run_command"));
    }

    @Test
    void theCacheKeepsIt() throws Exception {
        StringWriter written = new StringWriter();
        JsonSchemaCodec.write(schema, written);
        JsonSchema back = JsonSchemaCodec.read(new StringReader(written.toString())).orElseThrow();
        assertThat(back.tables()).containsKeys(ComponentInfo.CONTENT_TABLE, ComponentInfo.CONTENT_TABLE + "/click_event");
        assertThat(requireNonNull(back.variant(ComponentInfo.CONTENT_TABLE, "minecraft:translatable")).fields()).containsKey("with");
    }

    // --- objectives, storages and click commands -----------------------------------------------------------------

    private static final String NAMED = TITLE + "[{\"score\": {\"name\": \"@s\", \"objective\": \"kills\"}}, "
            + "{\"nbt\": \"a\", \"storage\": \"demo:data\"}, {\"text\": \"go\", \"click_event\": "
            + "{\"action\": \"run_command\", \"command\": \"/function demo:reward\"}}, {\"text\": \"x\", "
            + "\"click_event\": {\"action\": \"run_command\", \"command\": \"scoreboard players add @s deaths 1\"}}]}}";

    private LanguageSupport project(ProjectSymbols symbols) {
        return new Languages(FallbackGrammar.grammar(), GameKnowledge.EMPTY.withRegistries(VanillaSample.REGISTRIES)
                .withSchema(schema).withResources(VanillaSample.RESOURCES))
                .withDataPackFiles(List.of("demo/function/reward.mcfunction")).withSymbols(symbols).forFile(ADVANCEMENT);
    }

    @Test
    void objectivesStoragesAndClickCommandsAreSymbols() {
        List<SymbolUse> uses = support.symbols(NAMED);
        assertThat(uses).extracting(use -> use.key().describe())
                .contains("objective 'kills'", "storage 'demo:data'", "objective 'deaths'");
        assertThat(uses).allSatisfy(use -> assertThat(NAMED.substring(use.start(), use.end()))
                .isEqualTo(use.key().name().replace("minecraft:", "")));
    }

    @Test
    void theyLink() {
        LanguageSupport project = project(ProjectSymbols.EMPTY);
        assertThat(project.linkAt(NAMED, NAMED.indexOf("kills")).map(DocumentLink::root)).contains(DocumentLink.Root.SYMBOL);
        DocumentLink function = project.linkAt(NAMED, NAMED.indexOf("reward")).orElseThrow();
        assertThat(function.path()).isEqualTo("demo/function/reward.mcfunction");
        assertThat(NAMED.substring(function.start(), function.end())).isEqualTo("demo:reward");
    }

    @Test
    void objectivesCompleteAndWarnWhenNeverCreated() {
        ProjectSymbols symbols = ProjectSymbols.of(List.of(
                new SymbolUse(SymbolKey.of(SymbolKind.OBJECTIVE, "kills"), 0, 5, true),
                new SymbolUse(SymbolKey.of(SymbolKind.OBJECTIVE, "points"), 0, 6, true)));
        LanguageSupport project = project(symbols);
        String text = TITLE + "{\"score\": {\"name\": \"@s\", \"objective\": \"";
        assertThat(project.complete(text, text.length()).items()).extracting(CompletionItem::label)
                .contains("kills", "points");
        assertThat(project.diagnose(NAMED)).filteredOn(d -> d.severity() == Diagnostic.Severity.WEAK_WARNING)
                .extracting(Diagnostic::message).singleElement().asString().contains("'deaths'");
    }

    /** {@code translate} offers the client jar's keys and those of the project's lang files. */
    @Test
    void translateOffersTheTranslationKeys() {
        JsonLanguageSupport keys = (JsonLanguageSupport) new Languages(FallbackGrammar.grammar(),
                GameKnowledge.EMPTY.withRegistries(VanillaSample.REGISTRIES).withSchema(schema)
                        .withTranslations(List.of("item.minecraft.diamond")).withResources(VanillaSample.RESOURCES))
                .withSymbols(ProjectSymbols.of(List.of())
                        .withTranslations(List.of("item.demo.wand")))
                .forFile(ADVANCEMENT);
        String text = TITLE + "{\"translate\": \"|\"}}}";
        int caret = text.indexOf('|');
        assertThat(keys.complete(text.replace("|", ""), caret).items()).extracting(CompletionItem::label)
                .contains("item.minecraft.diamond", "item.demo.wand");
    }
}
