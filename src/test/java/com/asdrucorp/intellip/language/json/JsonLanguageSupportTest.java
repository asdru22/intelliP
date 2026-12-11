package com.asdrucorp.intellip.language.json;

import com.asdrucorp.intellip.language.CompletionItem;
import com.asdrucorp.intellip.language.CompletionResult;
import com.asdrucorp.intellip.language.Diagnostic;
import com.asdrucorp.intellip.language.DocumentLink;
import com.asdrucorp.intellip.language.SemanticToken;
import com.asdrucorp.intellip.language.TokenKind;
import com.asdrucorp.intellip.language.Typos;
import org.assertj.core.groups.Tuple;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

class JsonLanguageSupportTest {

    private static final String LOOT_TABLE = "C:/projects/demo/datapack/data/demo/loot_table/chest.json";
    private static final String RECIPE = "C:/projects/demo/datapack/data/demo/recipe/thing.json";
    private static final String ADVANCEMENT = "/home/me/demo/data/demo/advancement/first.json";

    /** Completion at the {@code |} in {@code text}. */
    private static CompletionResult complete(JsonLanguageSupport support, String text) {
        int caret = text.indexOf('|');
        return support.complete(text.replace("|", ""), caret);
    }

    private static List<String> labels(JsonLanguageSupport support, String text) {
        return complete(support, text).items().stream().map(CompletionItem::label).toList();
    }

    private static List<String> inserts(JsonLanguageSupport support, String text) {
        return complete(support, text).items().stream().map(CompletionItem::insertText).toList();
    }

    @Test
    void advancementRequirementsOfferTheFilesOwnCriteria() {
        JsonLanguageSupport support = VanillaSample.json(ADVANCEMENT);
        String text = "{\"criteria\": {\"a\": {}, \"b\": {}}, \"requirements\": [[\"a\"], [\"|\"]]}";
        assertThat(labels(support, text)).contains("a", "b");
        assertThat(labels(support, "{\"criteria\": {\"a\": {}}, \"rewards\": {\"function\": \"|\"}}")).doesNotContain("a");
    }

    // ---- highlighting ----

    @Test
    void keysStringsNumbersAndKeywordsAreColoredLikeJetBrainsJson() {
        JsonLanguageSupport support = VanillaSample.json(LOOT_TABLE);
        String line = "  \"name\": \"minecraft:stone\", \"weight\": -1.5e3, \"x\": [true, null]";

        List<SemanticToken> tokens = support.highlightLine(line);

        assertThat(tokens).extracting(SemanticToken::kind).containsExactly(
                TokenKind.NBT_KEY, TokenKind.PUNCTUATION, TokenKind.STRING, TokenKind.PUNCTUATION,
                TokenKind.NBT_KEY, TokenKind.PUNCTUATION, TokenKind.NUMBER, TokenKind.PUNCTUATION,
                TokenKind.NBT_KEY, TokenKind.PUNCTUATION, TokenKind.PUNCTUATION, TokenKind.BOOLEAN,
                TokenKind.PUNCTUATION, TokenKind.BOOLEAN, TokenKind.PUNCTUATION);
        assertThat(tokens.get(2)).isEqualTo(new SemanticToken(10, 17, TokenKind.STRING));
    }

    @Test
    void jsonHasNoLineComments() {
        assertThat(VanillaSample.json(LOOT_TABLE).lineComment()).isNull();
    }

    // ---- diagnostics ----

    @Test
    void syntaxErrorsAreErrorsWithLines() {
        List<Diagnostic> diagnostics = VanillaSample.json(LOOT_TABLE).diagnose("""
                {
                  "type": "minecraft:chest",
                }""");

        assertThat(diagnostics).singleElement().satisfies(d -> {
            assertThat(d.message()).contains("Trailing comma");
            assertThat(d.line()).isEqualTo(1);
            assertThat(d.severity()).isEqualTo(Diagnostic.Severity.ERROR);
        });
    }

    @Test
    void commandsAreNotValidatedAsCommands() {
        List<Diagnostic> diagnostics = VanillaSample.json(LOOT_TABLE).diagnose("say hello");
        assertThat(diagnostics).isNotEmpty().noneMatch(d -> d.message().contains("command"));
    }

    @Test
    void duplicateKeysAreWarnings() {
        String text = "{\"type\": \"minecraft:chest\", \"type\": \"minecraft:block\"}";
        assertThat(VanillaSample.json(LOOT_TABLE).diagnose(text)).singleElement().satisfies(d -> {
            assertThat(d.message()).isEqualTo("Duplicate key 'type'");
            assertThat(d.severity()).isEqualTo(Diagnostic.Severity.WARNING);
            assertThat(d.start()).isEqualTo(text.lastIndexOf("\"type\""));
        });
    }

    @Test
    void unknownRegistryEntriesAreWarningsWithASuggestion() {
        String text = """
                {"type": "minecraft:chest", "pools": [{"rolls": 1, "entries": [
                  {"type": "minecraft:item", "name": "minecraft:diamnd"},
                  {"type": "minecraft:itme"},
                  {"type": "minecraft:item", "name": "stone"}]}]}""";

        List<Diagnostic> diagnostics = VanillaSample.json(LOOT_TABLE).diagnose(text);

        assertThat(diagnostics).extracting(Diagnostic::message).containsExactly(
                "Unknown item 'minecraft:diamnd', did you mean 'minecraft:diamond'?",
                "Unknown loot_pool_entry_type 'minecraft:itme', did you mean 'minecraft:item'?");
        assertThat(diagnostics.getFirst().start()).isEqualTo(text.indexOf("\"minecraft:diamnd\""));
    }

    @Test
    void dataPackReferencesAreNotWarnedAbout() {
        // Like functions in commands: a missing advancement may come from another pack.
        assertThat(VanillaSample.json(ADVANCEMENT).diagnose("{\"parent\": \"other:nope\"}")).isEmpty();
    }

    // ---- completion: keys ----

    @Test
    void keysOfTheObjectsTypeAreSuggestedWithoutThePresentOnes() {
        String text = """
                {"type": "minecraft:chest", "pools": [{"rolls": 1, "entries": [
                  {"type": "minecraft:item", "|"}]}]}""";

        assertThat(labels(VanillaSample.json(LOOT_TABLE), text)).containsExactly("functions", "name", "weight");
    }

    @Test
    void keyDetailsShowTypesAndRegistries() {
        String text = "{\"type\": \"minecraft:chest\", \"pools\": [{\"entries\": [{\"type\": \"minecraft:item\", \"n|\"}]}]}";

        assertThat(complete(VanillaSample.json(LOOT_TABLE), text).items()).singleElement().satisfies(item -> {
            assertThat(item.label()).isEqualTo("name");
            assertThat(item.detail()).isEqualTo("string · item");
            assertThat(item.kind()).isEqualTo(CompletionItem.Kind.LITERAL);
        });
    }

    @Test
    void keyInsertTextDependsOnTheQuotes() {
        JsonLanguageSupport support = VanillaSample.json(ADVANCEMENT);

        assertThat(inserts(support, "{\"par|\"}")).containsExactly("parent");
        assertThat(inserts(support, """
                {"par|
                }""")).containsExactly("parent\": ");
        assertThat(inserts(support, "{par|}")).containsExactly("\"parent\": ");
        assertThat(complete(support, "{\"par|\"}").replaceStart()).isEqualTo(2);
    }

    @Test
    void anEmptyObjectSuggestsTheRootKeys() {
        assertThat(labels(VanillaSample.json(ADVANCEMENT), """
                {
                  |
                }"""))
                .containsExactly("criteria", "display", "parent", "requirements");
    }

    @Test
    void aTriggerTellsItsConditionsUnderAnyCriterionName() {
        JsonLanguageSupport support = VanillaSample.json(ADVANCEMENT);
        String text = "{\"criteria\": {\"my_name\": {\"trigger\": \"minecraft:inventory_changed\", \"|\"}}}";

        assertThat(labels(support, text)).containsExactly("conditions");
    }

    // ---- completion: values ----

    @Test
    void registryPositionsOfferTheWholeRegistry() {
        JsonLanguageSupport support = VanillaSample.json(LOOT_TABLE);
        String entry = "{\"type\": \"minecraft:chest\", \"pools\": [{\"entries\": [{\"type\": \"minecraft:item\", \"name\": \"%s\"}]}]}";

        assertThat(labels(support, entry.formatted("minecraft:dia|")))
                .containsExactly("minecraft:diamond", "minecraft:diamond_sword");
        assertThat(inserts(support, entry.formatted("sti|"))).containsExactly("minecraft:stick");
        assertThat(complete(support, entry.formatted("sti|")).items().getFirst().detail()).isEqualTo("item");
    }

    @Test
    void typeValuesOfferEveryTypeEvenOnesVanillaNeverWroteThere() {
        String text = "{\"type\": \"minecraft:chest\", \"pools\": [{\"entries\": [{\"type\": \"|\"}]}]}";

        assertThat(labels(VanillaSample.json(LOOT_TABLE), text)).containsExactly(
                "minecraft:alternatives", "minecraft:empty", "minecraft:item", "minecraft:tag");
        assertThat(labels(VanillaSample.json(RECIPE), "{\"type\": \"minecraft:sm|\"}"))
                .containsExactly("minecraft:smelting");
    }

    @Test
    void valuesAfterAColonAreQuoted() {
        String text = "{\"type\": \"minecraft:crafting_shaped\", \"result\": {\"id\": |}}";
        assertThat(inserts(VanillaSample.json(RECIPE), text)).contains("\"minecraft:diamond_sword\"");
    }

    @Test
    void unclosedStringsGetTheirClosingQuote() {
        assertThat(inserts(VanillaSample.json(RECIPE), """
                {"type": "minecraft:smel|
                }"""))
                .containsExactly("minecraft:smelting\"");
    }

    @Test
    void tagsAreOfferedWhereVanillaWritesTags() {
        String text = "{\"type\": \"minecraft:crafting_shapeless\", \"ingredients\": [\"#|\"]}";
        assertThat(labels(VanillaSample.json(RECIPE), text)).containsExactly("#minecraft:logs");
    }

    @Test
    void fixedStringsAndBooleansAreOffered() {
        assertThat(labels(VanillaSample.json(ADVANCEMENT), "{\"display\": {\"frame\": \"|\"}}"))
                .containsExactly("goal", "task");
        assertThat(inserts(VanillaSample.json(RECIPE), "{\"type\": \"minecraft:crafting_shaped\", \"show_notification\": |}"))
                .containsExactly("false", "true");
    }

    @Test
    void projectResourcesAreOfferedNextToVanillaOnes() {
        JsonLanguageSupport support = VanillaSample.json(ADVANCEMENT, "demo/advancement/first.json",
                "demo/advancement/second.json");

        assertThat(labels(support, "{\"parent\": \"|\"}")).containsExactly(
                "demo:first", "demo:second", "minecraft:story/mine", "minecraft:story/root");
    }

    @Test
    void anObjectsTypeFindsItsKeysEvenWhereVanillaHasNoSuchFile() {
        // Vanilla ships no item modifiers, but loot tables use the same functions.
        JsonLanguageSupport support = VanillaSample.json("C:/p/data/demo/item_modifier/count.json");

        assertThat(labels(support, "{\"function\": \"minecraft:set_count\", \"|\"}")).containsExactly("count");
    }

    @Test
    void numbersAndCommentsOfferNothing() {
        JsonLanguageSupport support = VanillaSample.json(LOOT_TABLE);
        assertThat(complete(support, "{\"pools\": [{\"rolls\": 1|}]}").items()).isEmpty();
        assertThat(complete(support, "|").items()).isEmpty();
        assertThat(complete(support, "{\"pools\": [{\"rolls\": 1,|}]}").items()).extracting(CompletionItem::label)
                .containsExactly("entries");
    }

    // ---- tags ----

    @Test
    void tagFilesOfferTheKindTheirFolderNames() {
        JsonLanguageSupport support = VanillaSample.json("C:/p/data/demo/tags/function/load.json",
                "demo/function/init.mcfunction", "demo/function/tick.mcfunction");

        assertThat(labels(support, "{\"|\"}")).containsExactly("replace", "values");
        assertThat(labels(support, "{\"values\": [\"|\"]}")).containsExactly(
                "#minecraft:tick", "demo:init", "demo:tick");
    }

    @Test
    void itemTagsOfferItemsAndItemTagsAndWarnAboutUnknownItems() {
        JsonLanguageSupport support = VanillaSample.json("C:/p/data/demo/tags/item/gems.json");

        assertThat(labels(support, "{\"values\": [\"minecraft:d|\"]}")).containsExactly("minecraft:diamond",
                "minecraft:diamond_sword");
        assertThat(support.diagnose("{\"values\": [\"minecraft:dimond\", \"#minecraft:logs\"]}"))
                .extracting(Diagnostic::message)
                .containsExactly("Unknown item 'minecraft:dimond', did you mean 'minecraft:diamond'?");
        // An optional entry may be from a mod that is not installed.
        assertThat(support.diagnose("{\"values\": [{\"id\": \"othermod:gem\", \"required\": false}]}")).isEmpty();
    }

    // ---- links ----

    @Test
    void referencesToProjectFilesAreLinks() {
        JsonLanguageSupport support = VanillaSample.json("C:/p/data/demo/tags/function/load.json",
                "demo/function/init.mcfunction");
        String text = "{\"values\": [\"demo:init\", \"minecraft:missing\"]}";

        Optional<DocumentLink> link = support.linkAt(text, text.indexOf("init"));

        assertThat(link).contains(new DocumentLink(text.indexOf("\"demo:init\""),
                text.indexOf("\"demo:init\"") + "\"demo:init\"".length(), "demo:init", "demo/function/init.mcfunction"));
        assertThat(support.linkAt(text, text.indexOf("missing"))).isEmpty();
        assertThat(support.linkAt(text, text.indexOf("values"))).isEmpty();
    }

    @Test
    void referencesToMissingDataPackFilesLinkMarkedMissing() {
        JsonLanguageSupport tag = VanillaSample.json("C:/p/data/demo/tags/function/load.json");
        String values = "{\"values\": [\"demo:nope\"]}";
        assertThat(tag.linkAt(values, values.indexOf("nope"))).hasValueSatisfying(link -> {
            assertThat(link.exists()).isFalse();
            assertThat(link.path()).isEqualTo("demo/function/nope.mcfunction");
        });

        JsonLanguageSupport advancement = VanillaSample.json(ADVANCEMENT);
        String parent = "{\"parent\": \"demo:nope\"}";
        assertThat(advancement.linkAt(parent, parent.indexOf("nope"))).hasValueSatisfying(link -> {
            assertThat(link.exists()).isFalse();
            assertThat(link.path()).isEqualTo("demo/advancement/nope.json");
        });
    }

    @Test
    void anAdvancementsParentLinksToTheProjectsAdvancement() {
        JsonLanguageSupport support = VanillaSample.json(ADVANCEMENT, "demo/advancement/root.json");
        String text = "{\"parent\": \"demo:root\"}";

        assertThat(support.linkAt(text, text.indexOf("root")))
                .map(DocumentLink::path).contains("demo/advancement/root.json");
    }

    // ---- files ----

    @Test
    void theFileKindComesFromItsPath() {
        assertThat(VanillaSample.json(LOOT_TABLE).file()).hasValueSatisfying(file -> {
            assertThat(file.kind().id()).isEqualTo("minecraft:loot_table");
            assertThat(file.id()).isEqualTo("demo:chest");
            assertThat(file.tag()).isFalse();
        });
        assertThat(VanillaSample.json("C:/somewhere/settings.json").file()).isEmpty();
    }

    @Test
    void closestFindsTyposOnly() {
        List<String> items = VanillaSample.REGISTRIES.entries("minecraft:item");
        assertThat(Typos.closest("minecraft:ston", items)).contains("minecraft:stone");
        assertThat(Typos.closest("minecraft:dia", items)).isEmpty();
        assertThat(Typos.closest("minecraft:banana", items)).isEmpty();
    }

    // ---- data components ----

    private static final String COMPONENTS = """
            {"type": "minecraft:chest", "pools": [{"entries": [{"type": "minecraft:item", "name": "minecraft:stone",
              "functions": [{"function": "minecraft:set_components", "components": {%s}}]}]}]}""";

    @Test
    void componentKeysComeFromTheItemComponentsReport() {
        JsonLanguageSupport support = VanillaSample.json(LOOT_TABLE);

        assertThat(labels(support, COMPONENTS.formatted("\"max|\""))).containsExactly(
                "minecraft:max_damage", "minecraft:max_stack_size");
        // Written without its namespace, or removed with '!', a component is still the same component.
        assertThat(labels(support, COMPONENTS.formatted("\"max_stack_size\": 1, \"!minecraft:max_damage\": {}, \"max|\"")))
                .isEmpty();
        assertThat(labels(support, COMPONENTS.formatted("\"item_model\": \"minecraft:dia|\"")))
                .containsExactly("minecraft:diamond", "minecraft:diamond_sword");
    }

    @Test
    void customItemModelsAreNotUnknownItems() {
        String text = COMPONENTS.formatted("\"item_model\": \"poopy:wanted\"");
        assertThat(VanillaSample.json(LOOT_TABLE).diagnose(text)).isEmpty();
    }

    // ---- resource pack assets ----

    @Test
    void anItemModelLinksToTheResourcePacksItemDefinition() {
        JsonLanguageSupport support = VanillaSample.jsonWithAssets(LOOT_TABLE, "poopy/items/wanted.json",
                "poopy/lang/en_us.json");
        String text = COMPONENTS.formatted("\"item_model\": \"poopy:wanted\"");

        assertThat(support.linkAt(text, text.indexOf("wanted"))).contains(new DocumentLink(
                text.indexOf("\"poopy:wanted\""), text.indexOf("\"poopy:wanted\"") + 14, "poopy:wanted",
                "poopy/items/wanted.json", DocumentLink.Root.ASSETS));
        assertThat(support.linkAt(text.replace("poopy:wanted", "poopy:missing"), text.indexOf("poopy") + 2)).isEmpty();
    }

    @Test
    void aTranslateKeyOfATextComponentIsATranslationLink() {
        String text = COMPONENTS.formatted("\"item_name\": {\"translate\": \"item.brt.minigun\", \"fallback\": \"x\"}");
        int start = text.indexOf("\"item.brt.minigun\"");

        assertThat(VanillaSample.json(LOOT_TABLE).linkAt(text, text.indexOf("minigun"))).contains(
                DocumentLink.translation(start, start + "\"item.brt.minigun\"".length(), "item.brt.minigun"));
        assertThat(VanillaSample.json(LOOT_TABLE).linkAt(text, text.indexOf("\"x\"") + 1)).isEmpty();
    }

    @Test
    void anItemModelSuggestsTheResourcePacksItemDefinitions() {
        JsonLanguageSupport support = VanillaSample.jsonWithAssets(LOOT_TABLE, "poopy/items/wanted.json",
                "poopy/items/other.json");

        assertThat(complete(support, COMPONENTS.formatted("\"item_model\": \"poo|\"")).items())
                .extracting(CompletionItem::label, CompletionItem::detail).containsExactly(
                        Tuple.tuple("poopy:other", "items · resource pack"),
                        Tuple.tuple("poopy:wanted", "items · resource pack"));
    }

    @Test
    void modelTexturesAndParentsLinkToTheResourcePack() {
        String model = "/p/resourcepack/assets/poopy/models/item/wand.json";
        JsonLanguageSupport support = VanillaSample.jsonWithAssets(model, "poopy/textures/item/wand.png",
                "poopy/models/item/base.json", "poopy/models/item/wand.json");
        String text = "{\"parent\": \"poopy:item/base\", \"textures\": {\"layer0\": \"poopy:item/wand\", \"particle\": \"#layer0\"}}";

        assertThat(support.linkAt(text, text.indexOf("item/wand"))).contains(new DocumentLink(
                text.indexOf("\"poopy:item/wand\""), text.indexOf("\"poopy:item/wand\"") + 17, "poopy:item/wand",
                "poopy/textures/item/wand.png", DocumentLink.Root.ASSETS));
        assertThat(support.linkAt(text, text.indexOf("item/base"))).map(DocumentLink::path)
                .contains("poopy/models/item/base.json");
        assertThat(support.linkAt(text, text.indexOf("#layer0") + 2)).isEmpty();
        assertThat(complete(support, "{\"textures\": {\"layer0\": \"poopy:|\"}}").items())
                .extracting(CompletionItem::label).containsExactly("poopy:item/wand");
    }

    @Test
    void positionsThatMustHoldARegistryEntryNameNoAssets() {
        // A loot entry's "name" is strictly an item, even if the resource pack has a "names" folder.
        JsonLanguageSupport support = VanillaSample.jsonWithAssets(LOOT_TABLE, "poopy/names/x.json");
        String text = "{\"type\": \"minecraft:chest\", \"pools\": [{\"entries\": [{\"type\": \"minecraft:item\", \"name\": \"poopy:|\"}]}]}";

        assertThat(labels(support, text)).isEmpty();
    }

    @Test
    void resourcePackFilesLinkByTheirKeyEvenOutsideDataPacks() {
        JsonLanguageSupport support = VanillaSample.jsonWithAssets("C:/p/resourcepack/assets/poopy/items/wanted.json",
                "poopy/models/item/paper.json");
        String text = "{\"model\": {\"type\": \"minecraft:model\", \"model\": \"poopy:item/paper\"}}";

        assertThat(support.linkAt(text, text.indexOf("item/paper"))).map(DocumentLink::path)
                .contains("poopy/models/item/paper.json");
    }

    @Test
    void jsonOpensIndentedBlocks() {
        assertThat(VanillaSample.json(LOOT_TABLE).indentsBlocks()).isTrue();
        assertThat(VanillaSample.languages().functions().indentsBlocks()).isFalse();
    }
}
