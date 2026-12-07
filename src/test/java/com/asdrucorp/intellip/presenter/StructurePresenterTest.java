package com.asdrucorp.intellip.presenter;

import com.asdrucorp.intellip.pixelart.Pixels;
import com.asdrucorp.intellip.pixelart.PngCodec;
import com.asdrucorp.intellip.project.WorldStructures;
import com.asdrucorp.intellip.structure.AssetSource;
import com.asdrucorp.intellip.structure.NbtIo;
import com.asdrucorp.intellip.structure.NbtTag;
import com.asdrucorp.intellip.structure.StructureScene;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

class StructurePresenterTest {

    static final class FakeStructureView implements StructureView {
        Listener listener;
        String title;
        String error;
        StructureScene scene;
        boolean cameraReset;
        int palettes;
        int height;
        int maxY;
        String details;
        String hovered;
        String worldCopy;
        boolean worldCopyEnabled;

        @Override
        public void setWorldCopy(String description, boolean enabled) {
            worldCopy = description;
            worldCopyEnabled = enabled;
        }

        @Override
        public void setListener(Listener listener) {
            this.listener = listener;
        }

        @Override
        public void showLoading(String message) {
            error = null;
        }

        @Override
        public void showError(String message) {
            error = message;
        }

        @Override
        public void showStructure(StructureScene scene, boolean resetCamera) {
            this.scene = scene;
            this.cameraReset = resetCamera;
        }

        @Override
        public void setPalettes(int count, int selected) {
            palettes = count;
        }

        @Override
        public void setLayers(int height, int maxY) {
            this.height = height;
            this.maxY = maxY;
        }

        @Override
        public void showDetails(String details) {
            this.details = details;
        }

        @Override
        public void showHovered(String text) {
            hovered = text;
        }

        @Override
        public void applyTheme(Theme theme) {
        }
    }

    @TempDir
    Path folder;

    private final FakeStructureView view = new FakeStructureView();
    private final List<String> messages = new ArrayList<>();

    private static NbtTag.CompoundTag compound(Object... keysAndValues) {
        Map<String, NbtTag> entries = new LinkedHashMap<>();
        for (int i = 0; i < keysAndValues.length; i += 2) {
            entries.put((String) keysAndValues[i], (NbtTag) keysAndValues[i + 1]);
        }
        return new NbtTag.CompoundTag(entries);
    }

    private static NbtTag.ListTag ints(int... values) {
        return NbtTag.ListTag.of(Arrays.stream(values).mapToObj(NbtTag.IntTag::new).toList());
    }

    private static NbtTag.CompoundTag block(int x, int y, int z, int state) {
        return compound("pos", ints(x, y, z), "state", new NbtTag.IntTag(state));
    }

    /** A 1×2×1 tower: stone below, a chest with a loot table above; or a structure with no size. */
    private Path write(boolean sized) throws IOException {
        NbtTag.CompoundTag chest = compound("pos", ints(0, 1, 0), "state", new NbtTag.IntTag(1),
                "nbt", compound("id", new NbtTag.StringTag("minecraft:chest"),
                        "LootTable", new NbtTag.StringTag("minecraft:chests/igloo_chest")));
        NbtTag.CompoundTag root = compound(
                "DataVersion", new NbtTag.IntTag(4671),
                "size", sized ? ints(1, 2, 1) : NbtTag.ListTag.of(List.of()),
                "palette", NbtTag.ListTag.of(List.of(
                        compound("Name", new NbtTag.StringTag("minecraft:stone")),
                        compound("Name", new NbtTag.StringTag("minecraft:chest")))),
                "blocks", NbtTag.ListTag.of(List.of(block(0, 0, 0, 0), chest)));
        Path file = folder.resolve("tower.nbt");
        Files.write(file, NbtIo.write(new NbtIo.NbtFile("", root, NbtIo.Compression.GZIP)));
        return file;
    }

    private StructurePresenter presenter() {
        Map<String, byte[]> files = new LinkedHashMap<>();
        files.put("assets/minecraft/blockstates/stone.json",
                "{\"variants\": {\"\": {\"model\": \"block/stone\"}}}".getBytes(StandardCharsets.UTF_8));
        files.put("assets/minecraft/models/block/stone.json", """
                {"textures": {"all": "block/stone"}, "elements": [{"from": [0, 0, 0], "to": [16, 16, 16],
                 "faces": {"up": {"texture": "#all", "cullface": "up"}, "down": {"texture": "#all", "cullface": "down"}}}]}"""
                .getBytes(StandardCharsets.UTF_8));
        PngCodec codec = new PngCodec() {
            @Override
            public Pixels decode(byte[] png) {
                return new Pixels(1, 1);
            }

            @Override
            public byte[] encode(Pixels pixels) {
                throw new UnsupportedOperationException();
            }
        };
        return new StructurePresenter(view, () -> AssetSource.of(files), codec, Runnable::run, Runnable::run,
                messages::add);
    }

    @Test
    void showsTheStructureWithDetails() throws IOException {
        presenter().open(write(true));

        assertThat(view.error).isNull();
        assertThat(view.scene).isNotNull();
        assertThat(view.cameraReset).isTrue();
        assertThat(view.palettes).isEqualTo(1);
        assertThat(view.height).isEqualTo(2);
        assertThat(view.maxY).isEqualTo(1);
        assertThat(view.details).contains("1 × 2 × 1", "2 blocks", "data version 4671", "1 state without model");
        // the chest has no model here: a full missing-texture cube, which hides the stone's top
        assertThat(view.scene.quads()).isEqualTo(1 + 6);
        assertThat(messages).singleElement().asString().contains("1 block states");
    }

    @Test
    void cuttingLayersMeshesAgainAndKeepsTheCamera() throws IOException {
        presenter().open(write(true));

        view.listener.onLayerChanged(0);

        assertThat(view.cameraReset).isFalse();
        assertThat(view.scene.quads()).isEqualTo(2);
    }

    @Test
    void hoveringABlockDescribesIt() throws IOException {
        presenter().open(write(true));

        view.listener.onBlockHovered(1);
        assertThat(view.hovered).isEqualTo("minecraft:chest at 0 1 0  ·  loot table minecraft:chests/igloo_chest");

        view.listener.onBlockHovered(-1);
        assertThat(view.hovered).isEmpty();
    }

    @Test
    void fileThatIsNoStructureShowsWhy() throws IOException {
        presenter().open(write(false));

        assertThat(view.scene).isNull();
        assertThat(view.error).contains("tower.nbt", "not a structure file");
    }

    @Test
    void brokenFileShowsWhy() throws IOException {
        Path file = folder.resolve("broken.nbt");
        Files.write(file, new byte[]{0x1F, (byte) 0x8B, 1, 2});

        presenter().open(file);

        assertThat(view.error).startsWith("Cannot show broken.nbt");
    }

    @Test
    void copyFromWorldReplacesTheFileWithTheWorldsStructure() throws IOException {
        Path datapack = folder.resolve("project/datapack");
        Path target = datapack.resolve("data/brt/structure/tower.nbt");
        Files.createDirectories(target.getParent());
        Files.copy(write(true), target);
        Path saved = folder.resolve("saves/Test/generated/brt/structures/tower.nbt");
        Files.createDirectories(saved.getParent());
        Files.write(saved, Files.readAllBytes(target));
        StructurePresenter presenter = presenter();
        presenter.setWorldSource(() -> Optional.of(new WorldStructures.Setup(
                folder.resolve("saves/Test"), folder.resolve("project"), List.of(datapack), "structure", List.of())));

        presenter.open(target);
        assertThat(view.worldCopy).startsWith("Same as brt:tower");
        assertThat(view.worldCopyEnabled).isFalse();

        Files.write(saved, new byte[]{1, 2, 3});
        presenter.reloadIfChanged(target);
        assertThat(view.worldCopy).startsWith("Replace this file with brt:tower");
        assertThat(view.worldCopyEnabled).isTrue();

        view.listener.onCopyFromWorldRequested();
        assertThat(target).hasBinaryContent(new byte[]{1, 2, 3});
        assertThat(messages).contains("Copied brt:tower from the world");
        assertThat(view.worldCopyEnabled).isFalse();
    }

    @Test
    void noWorldStructureHidesTheButton() throws IOException {
        StructurePresenter presenter = presenter();
        presenter.setWorldSource(() -> Optional.of(new WorldStructures.Setup(
                folder.resolve("saves/Test"), folder, List.of(), "structure", List.of())));

        presenter.open(write(true));

        assertThat(view.worldCopy).isNull();
    }
}
