package com.asdrucorp.intellip.project;

import com.google.gson.JsonPrimitive;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class ProjectSettingsStoreItemModifiersTest {

    @TempDir
    Path root;

    @Test
    void savesItemModifiersNextToOtherSettings() throws IOException {
        assertThat(ProjectSettingsStore.itemModifiers(root)).isEmpty();
        ProjectSettingsStore.save(root, new ProjectSettings("26.3", null));
        ProjectSettingsStore.saveItemModifiers(root, List.of(new JsonPrimitive("brt:item/add_tooltip_lore")));
        assertThat(ProjectSettingsStore.itemModifiers(root)).containsExactly(new JsonPrimitive("brt:item/add_tooltip_lore"));
        assertThat(ProjectSettingsStore.load(root).minecraftVersion()).isEqualTo("26.3");
        ProjectSettingsStore.save(root, new ProjectSettings("26.4", null));
        assertThat(ProjectSettingsStore.itemModifiers(root)).containsExactly(new JsonPrimitive("brt:item/add_tooltip_lore"));
        ProjectSettingsStore.saveItemModifiers(root, List.of());
        assertThat(ProjectSettingsStore.itemModifiers(root)).isEmpty();
    }
}
