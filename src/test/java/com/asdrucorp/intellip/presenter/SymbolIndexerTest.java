package com.asdrucorp.intellip.presenter;

import com.asdrucorp.intellip.language.FallbackGrammar;
import com.asdrucorp.intellip.language.symbol.ProjectSymbols;
import com.asdrucorp.intellip.language.symbol.SymbolIndex;
import com.asdrucorp.intellip.language.symbol.SymbolKey;
import com.asdrucorp.intellip.language.symbol.SymbolKind;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class SymbolIndexerTest {

    private static final SymbolKey KILLS = SymbolKey.of(SymbolKind.OBJECTIVE, "kills");
    private static final List<String> FILES = List.of("my_pack/function/load.mcfunction",
            "my_pack/function/tick.mcfunction", "my_pack/advancement/root.json");

    @TempDir
    Path temp;

    private final List<ProjectSymbols> published = new ArrayList<>();
    private final SymbolIndexer indexer = new SymbolIndexer(FallbackGrammar::languages, Runnable::run, Runnable::run);
    private Path pack;
    private Path load;
    private Path tick;

    @BeforeEach
    void project() throws IOException {
        indexer.setListener(published::add);
        pack = temp.resolve("datapack").toAbsolutePath().normalize();
        Path functions = Files.createDirectories(pack.resolve("data/my_pack/function"));
        Files.createDirectories(pack.resolve("data/my_pack/advancement"));
        Files.writeString(pack.resolve("pack.mcmeta"), "{}");
        Files.writeString(pack.resolve("data/my_pack/advancement/root.json"), "{}");
        load = Files.writeString(functions.resolve("load.mcfunction"), "scoreboard objectives add kills dummy\n");
        tick = Files.writeString(functions.resolve("tick.mcfunction"), "scoreboard players add @s kills 1\n");
    }

    private ProjectSymbols last() {
        return published.getLast();
    }

    @Test
    void indexesTheFunctionsOfTheProject() {
        indexer.projectScanned(List.of(pack), FILES);

        assertThat(last().isDefined(SymbolKind.OBJECTIVE, "kills")).isTrue();
        List<SymbolIndex.Occurrence> definitions = indexer.index().definitions(KILLS);
        assertThat(definitions).singleElement().satisfies(definition -> {
            assertThat(definition.file()).isEqualTo(load);
            assertThat(definition.line()).isZero();
            assertThat(definition.start()).isEqualTo("scoreboard objectives add ".length());
        });
        assertThat(indexer.index().usages(KILLS)).extracting(SymbolIndex.Occurrence::file).containsExactly(load, tick);
    }

    @Test
    void publishesOnlyChanges() {
        indexer.projectScanned(List.of(pack), FILES);
        indexer.projectScanned(List.of(pack), FILES);
        indexer.refresh();
        assertThat(published).hasSize(1);
    }

    @Test
    void openTabsWinOverTheDiskUntilClosed() {
        indexer.projectScanned(List.of(pack), FILES);

        indexer.documentChanged(tick, "scoreboard players add @s deaths 1\n");
        assertThat(last().names(SymbolKind.OBJECTIVE)).containsExactly("deaths", "kills");
        assertThat(indexer.index().usages(KILLS)).extracting(SymbolIndex.Occurrence::file).containsExactly(load);

        indexer.documentChanged(tick, null);
        assertThat(last().names(SymbolKind.OBJECTIVE)).containsExactly("kills");
        assertThat(indexer.index().usages(KILLS)).hasSize(2);
    }

    @Test
    void readsChangedAndForgetsDeletedFiles() throws IOException {
        indexer.projectScanned(List.of(pack), FILES);

        Files.writeString(tick, "tag @s add boss\n");
        indexer.projectScanned(List.of(pack), FILES);
        assertThat(last().names(SymbolKind.TAG)).containsExactly("boss");

        Files.delete(load);
        indexer.projectScanned(List.of(pack), FILES.subList(1, FILES.size()));
        assertThat(last().isDefined(SymbolKind.OBJECTIVE, "kills")).isFalse();
        assertThat(indexer.index().definitions(KILLS)).isEmpty();
    }

    @Test
    void filesOutsideThePacksAreNotIndexed() throws IOException {
        Path elsewhere = Files.writeString(temp.resolve("notes.mcfunction"), "tag @s add stray\n");
        indexer.projectScanned(List.of(pack), FILES);
        indexer.documentChanged(elsewhere, "tag @s add stray\n");
        assertThat(last().names(SymbolKind.TAG)).isEmpty();
    }

    @Test
    void theKeysOfTheResourcePacksLangFilesAreTranslations() throws IOException {
        Path resources = temp.resolve("resourcepack").toAbsolutePath().normalize();
        Path lang = Files.createDirectories(resources.resolve("assets/demo/lang"));
        Path english = Files.writeString(lang.resolve("en_us.json"), "{\"item.demo.wand\": \"Wand\"}");
        indexer.setResourcePacks(() -> List.of(resources));
        indexer.projectScanned(List.of(pack), FILES);
        assertThat(last().translations()).containsExactly("item.demo.wand");

        indexer.documentChanged(english, "{\"item.demo.wand\": \"Wand\", \"item.demo.orb\": \"Orb\"}");
        assertThat(last().translations()).containsExactly("item.demo.orb", "item.demo.wand");
        indexer.documentChanged(english, null);
        assertThat(last().translations()).containsExactly("item.demo.wand");
    }

    @Test
    void theKeysOfTheResourcePacksSoundsFilesAreSoundEvents() throws IOException {
        Path resources = temp.resolve("resourcepack").toAbsolutePath().normalize();
        Path namespace = Files.createDirectories(resources.resolve("assets/demo"));
        Path sounds = Files.writeString(namespace.resolve("sounds.json"), "{\"ui.click\": {\"sounds\": []}}");
        indexer.setResourcePacks(() -> List.of(resources));
        indexer.projectScanned(List.of(pack), FILES);
        assertThat(last().names(SymbolKind.SOUND)).containsExactly("demo:ui.click");
        assertThat(indexer.index().definitions(SymbolKey.of(SymbolKind.SOUND, "demo:ui.click")))
                .singleElement().satisfies(found -> assertThat(found.file()).isEqualTo(sounds));

        indexer.documentChanged(sounds, "{\"ui.click\": {}, \"ui.open\": {}}");
        assertThat(last().names(SymbolKind.SOUND)).containsExactly("demo:ui.click", "demo:ui.open");
        indexer.documentChanged(sounds, null);
        assertThat(last().names(SymbolKind.SOUND)).containsExactly("demo:ui.click");
    }
}
