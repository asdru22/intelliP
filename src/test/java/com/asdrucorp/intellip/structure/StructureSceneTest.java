package com.asdrucorp.intellip.structure;

import com.asdrucorp.intellip.pixelart.Pixels;
import com.asdrucorp.intellip.pixelart.PngCodec;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class StructureSceneTest {

    private static final PngCodec GRAY = new PngCodec() {
        @Override
        public Pixels decode(byte[] png) {
            return BlockModelsTest.filled(16, 16, 0xFF808080);
        }

        @Override
        public byte[] encode(Pixels pixels) {
            throw new UnsupportedOperationException();
        }
    };

    /** {@code blocks} as x, y, z, state index; palette stone, fence post. */
    private static StructureTemplate structure(int sx, int sy, int sz, int... blocks) {
        List<StructureTemplate.Block> list = new ArrayList<>();
        for (int i = 0; i < blocks.length; i += 4) {
            list.add(new StructureTemplate.Block(blocks[i], blocks[i + 1], blocks[i + 2], blocks[i + 3], null));
        }
        return new StructureTemplate(0, new StructureTemplate.Size(sx, sy, sz),
                List.of(List.of(BlockModelsTest.state("stone"), BlockModelsTest.state("fence")),
                        List.of(BlockModelsTest.state("fence"), BlockModelsTest.state("stone"))),
                list, List.of());
    }

    private static BlockLibrary library() {
        Map<String, byte[]> files = BlockModelsTest.pack();
        files.put("assets/minecraft/textures/block/stone.png", new byte[]{1});
        return BlockLibrary.load(List.of(BlockModelsTest.state("stone"), BlockModelsTest.state("fence")),
                AssetSource.of(files), GRAY);
    }

    @Test
    void facesBetweenFullBlocksAreHidden() {
        StructureTemplate two = structure(2, 1, 1, 0, 0, 0, 0, 1, 0, 0, 0);

        StructureScene scene = StructureScene.of(two, 0, 0, library());

        assertThat(scene.quads()).isEqualTo(10);
        assertThat(scene.block(0)).isEqualTo(two.blocks().getFirst());
    }

    @Test
    void cuttingLayersShowsTheFacesBelow() {
        StructureTemplate stack = structure(1, 2, 1, 0, 0, 0, 0, 0, 1, 0, 0);

        assertThat(StructureScene.of(stack, 0, 1, library()).quads()).isEqualTo(10);
        assertThat(StructureScene.of(stack, 0, 0, library()).quads()).isEqualTo(6);
    }

    @Test
    void anotherPaletteDrawsOtherStates() {
        StructureTemplate two = structure(2, 1, 1, 0, 0, 0, 0, 1, 0, 0, 1);

        // palette 0: stone and a post (whose face has no cullface); palette 1: a post and stone
        assertThat(StructureScene.of(two, 0, 0, library()).quads()).isEqualTo(6 + 1);
        assertThat(StructureScene.of(two, 1, 0, library()).quads()).isEqualTo(1 + 6);
    }

    @Test
    void rasterizerDrawsTheBlockAndPicksIt() {
        StructureTemplate one = structure(1, 1, 1, 0, 0, 0, 0);
        StructureScene scene = StructureScene.of(one, 0, 0, library());
        Rasterizer rasterizer = new Rasterizer(64, 64);
        Camera camera = Camera.looking(one.size(), 64, 64);

        rasterizer.render(scene, camera, 0xFF000000, 0);

        int centre = rasterizer.pixels()[32 * 64 + 32];
        assertThat(centre).isNotEqualTo(0xFF000000);
        assertThat(rasterizer.blockAt(32, 32)).isZero();
        assertThat(rasterizer.blockAt(0, 0)).isEqualTo(-1);
        assertThat(rasterizer.pixels()[0]).isEqualTo(0xFF000000);
    }

    @Test
    void topFaceIsBrightestFromAbove() {
        StructureTemplate one = structure(1, 1, 1, 0, 0, 0, 0);
        StructureScene scene = StructureScene.of(one, 0, 0, library());
        Rasterizer rasterizer = new Rasterizer(64, 64);
        Camera above = new Camera(0, Math.toRadians(89), 40, 0.5, 0.5, 0.5, 0, 0);

        rasterizer.render(scene, above, 0xFF000000, 0);

        assertThat(rasterizer.pixels()[32 * 64 + 32]).isEqualTo(0xFF808080);
    }
}
