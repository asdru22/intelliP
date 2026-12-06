package com.asdrucorp.intellip.blockbench;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ModelTexturesTest {

    @TempDir
    Path root;

    @Test
    void modelsAreJsonFilesBelowAssetsNamespaceModels() {
        assertThat(ModelTextures.isModel(Path.of("rp", "assets", "brt", "models", "item", "minigun.json"))).isTrue();
        assertThat(ModelTextures.isModel(Path.of("rp", "assets", "brt", "models", "cube.json"))).isTrue();
        assertThat(ModelTextures.isModel(Path.of("assets", "assets", "brt", "models", "a.json"))).isTrue();
        assertThat(ModelTextures.isModel(Path.of("rp", "assets", "brt", "textures", "item", "minigun.png"))).isFalse();
        assertThat(ModelTextures.isModel(Path.of("rp", "assets", "brt", "items", "minigun.json"))).isFalse();
        assertThat(ModelTextures.isModel(Path.of("rp", "assets", "brt", "models", "notes.txt"))).isFalse();
        assertThat(ModelTextures.isModel(Path.of("dp", "data", "brt", "models", "a.json"))).isFalse();
        assertThat(ModelTextures.isModel(Path.of("rp", "assets", "models", "a.json"))).isFalse();
        assertThat(ModelTextures.isModel(null)).isFalse();
    }

    @Test
    void locationsAreNormalizedAndReferencesSkipped() {
        String model = """
                {"textures": {"0": "brt:item/minigun", "1": "block/stone", "particle": "#0", "dup": "minecraft:block/stone",
                              "bad": "../../secret", "num": 3}}
                """;
        assertThat(ModelTextures.locations(model)).containsExactly("brt:item/minigun", "minecraft:block/stone");
        assertThat(ModelTextures.locations("{not json")).isEmpty();
        assertThat(ModelTextures.locations("{\"parent\": \"item/generated\"}")).isEmpty();
    }

    @Test
    void loadsTexturesFromTheModelsPackThenOtherPacks() throws IOException {
        Path rp = root.resolve("rp");
        Path other = root.resolve("other");
        Path model = write(rp.resolve("assets/brt/models/item/minigun.json"), "{}".getBytes());
        write(rp.resolve("assets/brt/textures/item/minigun.png"), new byte[]{1, 2});
        write(other.resolve("assets/brt/textures/item/minigun.png"), new byte[]{9});
        write(other.resolve("assets/brt/textures/item/barrel.png"), new byte[]{3});

        Map<String, String> textures = ModelTextures.load(model, """
                {"textures": {"0": "brt:item/minigun", "1": "brt:item/barrel", "2": "block/stone"}}
                """, List.of(rp, other));

        assertThat(textures).containsOnlyKeys("brt:item/minigun", "brt:item/barrel");
        assertThat(textures.get("brt:item/minigun"))
                .isEqualTo("data:image/png;base64," + Base64.getEncoder().encodeToString(new byte[]{1, 2}));
        assertThat(textures.get("brt:item/barrel"))
                .isEqualTo("data:image/png;base64," + Base64.getEncoder().encodeToString(new byte[]{3}));
    }

    @Test
    void savesOverTheFileTexturesWereReadFrom() throws IOException {
        Path rp = root.resolve("rp");
        Path other = root.resolve("other");
        Path model = write(rp.resolve("assets/brt/models/item/minigun.json"), "{}".getBytes());
        Path barrel = write(other.resolve("assets/brt/textures/item/barrel.png"), new byte[]{3});

        Path written = ModelTextures.save(model, "brt:item/barrel", new byte[]{7, 7}, List.of(rp, other));

        assertThat(written).isEqualTo(barrel);
        assertThat(Files.readAllBytes(barrel)).containsExactly(7, 7);
    }

    @Test
    void savesNewTexturesIntoTheModelsPack() throws IOException {
        Path rp = root.resolve("rp");
        Path model = write(rp.resolve("assets/brt/models/item/minigun.json"), "{}".getBytes());

        Path written = ModelTextures.save(model, "brt:item/new/skin", new byte[]{5}, List.of(rp));

        assertThat(written).isEqualTo(rp.resolve("assets/brt/textures/item/new/skin.png"));
        assertThat(Files.readAllBytes(written)).containsExactly(5);
    }

    @Test
    void refusesLocationsThatLeaveTheTexturesFolder() throws IOException {
        Path rp = root.resolve("rp");
        Path model = write(rp.resolve("assets/brt/models/item/minigun.json"), "{}".getBytes());

        assertThatThrownBy(() -> ModelTextures.save(model, "brt:../../../evil", new byte[]{1}, List.of(rp)))
                .isInstanceOf(IOException.class);
        assertThatThrownBy(() -> ModelTextures.save(model, "#0", new byte[]{1}, List.of(rp)))
                .isInstanceOf(IOException.class);
    }

    private static Path write(Path file, byte[] bytes) throws IOException {
        Files.createDirectories(file.getParent());
        return Files.write(file, bytes);
    }
}
