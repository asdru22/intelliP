package com.asdrucorp.intellip.structure;

import com.asdrucorp.intellip.pixelart.Pixels;
import com.asdrucorp.intellip.pixelart.PngCodec;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

class BlockModelsTest {

    static final String CUBE = """
            {"elements": [{"from": [0, 0, 0], "to": [16, 16, 16], "faces": {
              "down":  {"texture": "#down", "cullface": "down"},
              "up":    {"texture": "#up", "cullface": "up"},
              "north": {"texture": "#north", "cullface": "north"},
              "south": {"texture": "#south", "cullface": "south"},
              "west":  {"texture": "#west", "cullface": "west"},
              "east":  {"texture": "#east", "cullface": "east"}}}]}""";
    static final String CUBE_ALL = """
            {"parent": "block/cube", "textures": {"particle": "#all", "down": "#all", "up": "#all", "north": "#all",
              "east": "#all", "south": "#all", "west": "#all"}}""";

    /** The files of a tiny resource pack: stone, a furnace-like front, a fence-like multipart, a chest. */
    static Map<String, byte[]> pack() {
        Map<String, byte[]> files = new HashMap<>();
        put(files, "assets/minecraft/models/block/cube.json", CUBE);
        put(files, "assets/minecraft/models/block/cube_all.json", CUBE_ALL);
        put(files, "assets/minecraft/blockstates/stone.json", "{\"variants\": {\"\": {\"model\": \"block/stone\"}}}");
        put(files, "assets/minecraft/models/block/stone.json",
                "{\"parent\": \"minecraft:block/cube_all\", \"textures\": {\"all\": \"minecraft:block/stone\"}}");
        put(files, "assets/minecraft/blockstates/sign.json", """
                {"variants": {"facing=north": {"model": "block/front"}, "facing=east": {"model": "block/front", "y": 90}}}""");
        put(files, "assets/minecraft/models/block/front.json", """
                {"textures": {"front": {"sprite": "block/front", "force_translucent": true}},
                 "elements": [{"from": [0, 0, 0], "to": [16, 16, 1],
                   "faces": {"north": {"texture": "#front", "cullface": "north", "tintindex": 0}}}]}""");
        put(files, "assets/minecraft/blockstates/fence.json", """
                {"multipart": [
                  {"apply": {"model": "block/post"}},
                  {"when": {"north": "true"}, "apply": {"model": "block/post"}},
                  {"when": {"OR": [{"east": "true"}, {"west": "low|tall"}]}, "apply": {"model": "block/post"}}]}""");
        put(files, "assets/minecraft/models/block/post.json", """
                {"textures": {"t": "block/stone"},
                 "elements": [{"from": [6, 0, 6], "to": [10, 16, 10], "faces": {"up": {"texture": "#t"}}}]}""");
        put(files, "assets/minecraft/blockstates/chest.json", "{\"variants\": {\"facing=north\": {\"model\": \"block/chest\"}}}");
        put(files, "assets/minecraft/models/block/chest.json", "{\"textures\": {\"particle\": \"block/oak_planks\"}}");
        return files;
    }

    private static void put(Map<String, byte[]> files, String path, String text) {
        files.put(path, text.getBytes(StandardCharsets.UTF_8));
    }

    static StructureTemplate.BlockState state(String name, String... properties) {
        Map<String, String> map = new LinkedHashMap<>();
        for (int i = 0; i < properties.length; i += 2) {
            map.put(properties[i], properties[i + 1]);
        }
        return new StructureTemplate.BlockState(name, map);
    }

    private final BlockModels models = new BlockModels(AssetSource.of(pack()));

    @Test
    void cubeFollowsParentsAndResolvesTextureReferences() {
        BlockModels.BlockModel stone = models.of(state("minecraft:stone"));

        assertThat(stone.missing()).isFalse();
        assertThat(stone.fullCube()).isTrue();
        assertThat(stone.quads()).hasSize(6);
        assertThat(stone.textures()).containsExactly("minecraft:block/stone");
        assertThat(stone.quads()).extracting(Quad::cull).containsExactlyInAnyOrder(Direction.values());
    }

    @Test
    void facesAreShadedByDirection() {
        Map<Direction, Integer> colors = new HashMap<>();
        models.of(state("stone")).quads().forEach(quad -> colors.put(quad.cull(), quad.color()));

        assertThat(colors.get(Direction.UP)).isEqualTo(0xFFFFFF);
        assertThat(colors.get(Direction.DOWN) & 0xFF).isEqualTo(128);
        assertThat(colors.get(Direction.NORTH) & 0xFF).isEqualTo(204);
        assertThat(colors.get(Direction.EAST) & 0xFF).isEqualTo(153);
    }

    @Test
    void defaultUvsShowTheElementsBox() {
        Quad north = models.of(state("stone")).quads().stream()
                .filter(quad -> quad.cull() == Direction.NORTH).findFirst().orElseThrow();
        // top-left corner seen from the north is the east top corner, texture's top-left
        assertThat(north.xyz()).containsExactly(1, 1, 0, 0, 1, 0, 0, 0, 0, 1, 0, 0);
        assertThat(north.uv()).containsExactly(0, 0, 1, 0, 1, 1, 0, 1);
    }

    @Test
    void variantRotationTurnsFacesAndTheirCulling() {
        Quad north = models.of(state("minecraft:sign", "facing", "north")).quads().getFirst();
        Quad east = models.of(state("minecraft:sign", "facing", "east")).quads().getFirst();

        assertThat(north.cull()).isEqualTo(Direction.NORTH);
        assertThat(east.cull()).isEqualTo(Direction.EAST);
        float[] normal = BlockModels.normal(east.xyz());
        assertThat(normal[0]).isPositive();
        assertThat(normal[2]).isCloseTo(0, within(1e-5f));
        // the plate turned to the east side of the block
        for (int i = 0; i < 12; i += 3) {
            assertThat(east.xyz()[i]).isCloseTo(1, within(1e-5f));
        }
    }

    @Test
    void spriteObjectsAndTintsAreRead() {
        Quad front = models.of(state("sign", "facing", "north")).quads().getFirst();

        assertThat(front.texture()).isEqualTo("minecraft:block/front");
        assertThat(front.color()).isNotEqualTo(0xFFFFFF).isNotEqualTo(0xCCCCCC);
    }

    @Test
    void multipartAppliesEveryPartWhoseConditionHolds() {
        assertThat(models.of(state("fence", "north", "false", "east", "false", "west", "none")).quads()).hasSize(1);
        assertThat(models.of(state("fence", "north", "true", "east", "false", "west", "none")).quads()).hasSize(2);
        assertThat(models.of(state("fence", "north", "true", "east", "false", "west", "tall")).quads()).hasSize(3);
        assertThat(models.of(state("fence", "north", "false", "east", "true", "west", "none")).quads()).hasSize(2);
        assertThat(models.of(state("fence")).fullCube()).isFalse();
    }

    @Test
    void conditionsMatchLikeTheGame() {
        assertThat(BlockModels.matches("", Map.of("a", "b"))).isTrue();
        assertThat(BlockModels.matches("a=b,c=d", Map.of("a", "b", "c", "d", "e", "f"))).isTrue();
        assertThat(BlockModels.matches("a=b,c=x", Map.of("a", "b", "c", "d"))).isFalse();
    }

    @Test
    void blocksTheGameDrawsInCodeBecomeABoxOfTheirParticleTexture() {
        BlockModels.BlockModel chest = models.of(state("chest", "facing", "north"));

        assertThat(chest.missing()).isFalse();
        assertThat(chest.fullCube()).isFalse();
        assertThat(chest.quads()).hasSize(6);
        assertThat(chest.textures()).containsExactly("minecraft:block/oak_planks");
    }

    @Test
    void unknownBlocksAreMissingAndInvisibleOnesDrawNothing() {
        assertThat(models.of(state("mymod:thing")).missing()).isTrue();
        assertThat(models.of(state("mymod:thing")).quads()).hasSize(6);
        assertThat(models.of(state("minecraft:structure_void")).quads()).isEmpty();
        assertThat(models.of(state("minecraft:water")).textures()).containsExactly("minecraft:block/water_still");
    }

    @Test
    void faceRotationTurnsTheTextureClockwise() {
        float[] uv = BlockModels.uvCorners(new float[]{0, 0, 16, 16}, 90);
        // the texture's top-left corner is now at the face's top-right
        assertThat(uv[2]).isZero();
        assertThat(uv[3]).isZero();
    }

    @Test
    void libraryLoadsTexturesAndTellsWhichBlocksHideTheirNeighbours() {
        Map<String, byte[]> files = pack();
        files.put("assets/minecraft/textures/block/stone.png", new byte[]{1});
        files.put("assets/minecraft/textures/block/front.png", new byte[]{2});
        PngCodec codec = new PngCodec() {
            @Override
            public Pixels decode(byte[] png) {
                // stone: opaque, 16×32 (two animation frames); front: partly transparent
                return png[0] == 1 ? filled(16, 32, 0xFF808080) : filled(16, 16, 0x80FF0000);
            }

            @Override
            public byte[] encode(Pixels pixels) {
                throw new UnsupportedOperationException();
            }
        };

        BlockLibrary library = BlockLibrary.load(List.of(state("stone"), state("sign", "facing", "north"),
                state("mymod:thing")), AssetSource.of(files), codec);

        assertThat(library.texture("minecraft:block/stone").height()).isEqualTo(16);
        assertThat(library.texture("minecraft:block/stone").opaque()).isTrue();
        assertThat(library.texture("minecraft:block/front").translucent()).isTrue();
        assertThat(library.texture("minecraft:block/nothing")).isSameAs(Texture.MISSING);
        assertThat(library.occludes(state("stone"))).isTrue();
        assertThat(library.occludes(state("sign", "facing", "north"))).isFalse();
        assertThat(library.missing()).isEqualTo(1);
    }

    static Pixels filled(int width, int height, int color) {
        Pixels pixels = new Pixels(width, height);
        pixels.fill(color);
        return pixels;
    }
}
