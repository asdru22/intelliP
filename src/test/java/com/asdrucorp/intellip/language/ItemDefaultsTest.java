package com.asdrucorp.intellip.language;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

class ItemDefaultsTest {

    @TempDir
    Path reports;

    @Test
    void readsEachItemsReportWhenAsked() throws IOException {
        Files.writeString(reports.resolve("stick.json"), "{\"components\": {\"minecraft:max_stack_size\": 64}}");
        Files.writeString(reports.resolve("broken.json"), "{");
        ItemDefaults defaults = ItemDefaults.fromReports(reports);

        assertThat(defaults.components("minecraft:stick")).hasValueSatisfying(
                components -> assertThat(components.get("minecraft:max_stack_size").getAsInt()).isEqualTo(64));
        assertThat(defaults.components("stick")).isPresent();
        assertThat(defaults.components("minecraft:missing")).isEmpty();
        assertThat(defaults.components("minecraft:broken")).isEmpty();
        assertThat(defaults.components("brt:stick")).isEmpty();
        assertThat(defaults.components("minecraft:../stick")).isEmpty();
        assertThat(ItemDefaults.EMPTY.components("minecraft:stick")).isEmpty();
    }

    @Test
    void answersCopies() throws IOException {
        Files.writeString(reports.resolve("stick.json"), "{\"components\": {}}");
        ItemDefaults defaults = ItemDefaults.fromReports(reports);

        defaults.components("stick").orElseThrow().addProperty("minecraft:rarity", "epic");
        assertThat(defaults.components("stick").orElseThrow().size()).isZero();
    }
}
