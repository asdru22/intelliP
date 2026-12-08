package com.asdrucorp.intellip.project;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class PackFilterTest {

    private static final String MCMETA = """
            {"pack": {"pack_format": 48, "description": "x"}, "overlays": {"entries": []}}
            """;

    @Test
    void fileBecomesAnAnchoredPatternBelowItsNamespace() {
        PackFilter.Target target = PackFilter.target("data/minecraft/worldgen/structure/village_plains.json", false)
                .orElseThrow();

        assertThat(target.data()).isTrue();
        assertThat(target.display()).isEqualTo("minecraft:worldgen/structure/village_plains.json");
        assertThat(target.pattern()).isEqualTo(
                new PackFilter.Pattern("^minecraft$", "^worldgen/structure/village_plains\\.json$"));
        assertThat(target.pattern().matches("minecraft", "worldgen/structure/village_plains.json")).isTrue();
        assertThat(target.pattern().matches("minecraft", "worldgen/structure/village_plainsXjson")).isFalse();
        assertThat(target.pattern().matches("other", "worldgen/structure/village_plains.json")).isFalse();
    }

    @Test
    void folderRemovesEverythingBelowItAndNamespaceEverythingInIt() {
        PackFilter.Pattern folder = PackFilter.target("assets/minecraft/textures/block", true).orElseThrow().pattern();
        assertThat(folder).isEqualTo(new PackFilter.Pattern("^minecraft$", "^textures/block/"));
        assertThat(folder.matches("minecraft", "textures/block/stone.png")).isTrue();
        assertThat(folder.matches("minecraft", "textures/blocks.png")).isFalse();

        assertThat(PackFilter.target("data/minecraft", true).orElseThrow().pattern())
                .isEqualTo(new PackFilter.Pattern("^minecraft$", null));
        assertThat(PackFilter.target("data", true)).isEmpty();
        assertThat(PackFilter.target("other/minecraft/x.json", false)).isEmpty();
    }

    @Test
    void addsToTheFilterSectionAndKeepsOtherKeys() {
        PackFilter.Pattern stick = new PackFilter.Pattern("^minecraft$", "^recipe/stick\\.json$");
        String once = PackFilter.withPattern(MCMETA, stick);
        String twice = PackFilter.withPattern(once, new PackFilter.Pattern("^minecraft$", null));

        JsonObject root = JsonParser.parseString(twice).getAsJsonObject();
        assertThat(root.getAsJsonObject("pack").get("pack_format").getAsInt()).isEqualTo(48);
        assertThat(root.has("overlays")).isTrue();
        assertThat(twice).contains("\"path\": \"^recipe/stick\\\\.json$\"");
        assertThat(PackFilter.patterns(twice))
                .containsExactly(stick, new PackFilter.Pattern("^minecraft$", null));
    }

    @Test
    void knowsWhatIsAlreadyRemoved() {
        List<PackFilter.Pattern> patterns = List.of(new PackFilter.Pattern("^minecraft$", "^recipe/"));

        assertThat(PackFilter.target("data/minecraft/recipe/stick.json", false).orElseThrow().removedBy(patterns))
                .isTrue();
        assertThat(PackFilter.target("data/minecraft/recipe/sub", true).orElseThrow().removedBy(patterns)).isTrue();
        assertThat(PackFilter.target("data/minecraft/recipe", true).orElseThrow().removedBy(patterns)).isTrue();
        assertThat(PackFilter.target("data/minecraft/loot_table", true).orElseThrow().removedBy(patterns)).isFalse();
        assertThat(PackFilter.target("data/minecraft", true).orElseThrow().removedBy(patterns)).isFalse();
        assertThat(PackFilter.target("data/minecraft/advancement/a.json", false).orElseThrow()
                .removedBy(List.of(new PackFilter.Pattern(null, null)))).isTrue();
    }

    @Test
    void invalidTextHasNoPatterns() {
        assertThat(PackFilter.patterns("{")).isEmpty();
        assertThat(PackFilter.patterns(MCMETA)).isEmpty();
    }
}
