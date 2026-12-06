package com.asdrucorp.intellip.minecraft;

import static org.assertj.core.api.Assertions.assertThat;

import com.asdrucorp.intellip.language.RegistryData;
import com.asdrucorp.intellip.language.json.CodecType;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class RegisteredVariantsTest {

    private static final CodecType ANY = new CodecType.Record("any");

    /** A loop's guard is not followed ({@code if (action.isAllowedFromServer())}): the registry report has the last word. */
    @Test
    void typesTheRegistryDoesNotHoldAreDropped() {
        RegistryData registries = new RegistryData(Map.of("minecraft:dialog_action_type", List.of("minecraft:open_url")));

        Map<String, Map<String, CodecType>> kept = MinecraftDataService.registered(Map.of(
                "minecraft:dialog_action_type", Map.of("minecraft:open_url", ANY, "minecraft:open_file", ANY),
                "mapper:item_models", Map.of("minecraft:model", ANY)), registries);

        assertThat(kept.get("minecraft:dialog_action_type")).containsOnlyKeys("minecraft:open_url");
        // tables of no registry in the report (id mappers) stay whole
        assertThat(kept.get("mapper:item_models")).containsOnlyKeys("minecraft:model");
    }
}
