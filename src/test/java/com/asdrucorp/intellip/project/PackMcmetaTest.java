package com.asdrucorp.intellip.project;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class PackMcmetaTest {

    private static final PackFormats MODERN = new PackFormats(new PackVersion(120, 0), new PackVersion(97, 1));
    private static final PackFormats LEGACY = new PackFormats(PackVersion.of(48), PackVersion.of(34));

    @Test
    void modernDataPackUsesMinAndMaxFormat() {
        String text = PackMcmeta.dataPack(MODERN, "Graph thing");
        assertThat(text).isEqualTo("""
                {
                  "pack": {
                    "min_format": [120, 0],
                    "max_format": [120, 0],
                    "description": ["Graph thing"]
                  }
                }
                """);
    }

    @Test
    void modernResourcePackUsesTheResourceFormat() {
        JsonObject pack = parse(PackMcmeta.resourcePack(MODERN, "Graph thing"));
        assertThat(pack.getAsJsonArray("min_format").toString()).isEqualTo("[97,1]");
        assertThat(pack.getAsJsonArray("max_format").toString()).isEqualTo("[97,1]");
        assertThat(pack.has("pack_format")).isFalse();
    }

    @Test
    void olderVersionsUsePackFormat() {
        JsonObject data = parse(PackMcmeta.dataPack(LEGACY, "Old"));
        assertThat(data.get("pack_format").getAsInt()).isEqualTo(48);
        assertThat(data.has("min_format")).isFalse();
        assertThat(parse(PackMcmeta.resourcePack(LEGACY, "Old")).get("pack_format").getAsInt()).isEqualTo(34);
    }

    @Test
    void thresholdIsTheFirstFormatThatUnderstandsMinMax() {
        assertThat(parse(PackMcmeta.dataPack(new PackFormats(PackVersion.of(81), PackVersion.of(64)), "x"))
                .has("pack_format")).isTrue();
        assertThat(parse(PackMcmeta.dataPack(new PackFormats(PackVersion.of(82), PackVersion.of(65)), "x"))
                .has("min_format")).isTrue();
        assertThat(parse(PackMcmeta.resourcePack(new PackFormats(PackVersion.of(82), PackVersion.of(65)), "x"))
                .has("min_format")).isTrue();
    }

    @Test
    void descriptionIsEscaped() {
        String tricky = """
                Say "hi" \\ bye""";
        JsonObject pack = parse(PackMcmeta.dataPack(MODERN, tricky));
        assertThat(pack.getAsJsonArray("description").get(0).getAsString()).isEqualTo(tricky);
    }

    @Test
    void readsEitherFormatShape() {
        assertThat(PackMcmeta.formatOf(PackMcmeta.dataPack(MODERN, "x"))).contains(new PackVersion(120, 0));
        assertThat(PackMcmeta.formatOf(PackMcmeta.dataPack(LEGACY, "x"))).contains(PackVersion.of(48));
        assertThat(PackMcmeta.formatOf("{\"pack\": {\"min_format\": 81, \"max_format\": 90}}")).contains(PackVersion.of(81));
        assertThat(PackMcmeta.formatOf("{\"pack\": {}}")).isEmpty();
        assertThat(PackMcmeta.formatOf("not json {")).isEmpty();
    }

    @Test
    void movingToAnotherFormatReplacesEveryFormatKeyAndKeepsTheRest() {
        String old = """
                {"pack": {"description": "Old", "pack_format": 48, "supported_formats": [40, 48]}, "filter": {"block": []}}
                """;
        String moved = PackMcmeta.withFormat(old, new PackVersion(121, 0), PackFormats.DATA_MIN_MAX_FORMAT_SINCE);
        JsonObject pack = parse(moved);
        assertThat(pack.keySet()).containsExactly("min_format", "max_format", "description");
        assertThat(pack.getAsJsonArray("max_format").toString()).isEqualTo("[121,0]");
        assertThat(JsonParser.parseString(moved).getAsJsonObject().has("filter")).isTrue();

        JsonObject back = parse(PackMcmeta.withFormat(moved, PackVersion.of(48), PackFormats.DATA_MIN_MAX_FORMAT_SINCE));
        assertThat(back.keySet()).containsExactly("pack_format", "description");
        assertThat(back.get("pack_format").getAsInt()).isEqualTo(48);
    }

    private static JsonObject parse(String mcmeta) {
        return JsonParser.parseString(mcmeta).getAsJsonObject().getAsJsonObject("pack");
    }
}
