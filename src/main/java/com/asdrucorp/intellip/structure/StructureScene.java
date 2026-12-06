package com.asdrucorp.intellip.structure;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The quads of a whole structure, ready for {@link Rasterizer}: every block's model moved to its position, faces hidden
 * the way the game hides them (a face with a {@code cullface} touching a full opaque block, or a full block of the same
 * kind: glass next to glass, water next to water), flattened into arrays. Immutable.
 */
public final class StructureScene {

    /** Nothing to draw. */
    public static final StructureScene EMPTY = new StructureScene(new StructureTemplate.Size(0, 0, 0), List.of(),
            new float[0], new float[0], new int[0], new int[0], new int[0], List.of());

    private final StructureTemplate.Size size;
    private final List<StructureTemplate.Block> blocks;
    /** Corners, 12 floats per quad, in blocks. */
    final float[] xyz;
    /** Texture coordinates, 8 floats per quad. */
    final float[] uv;
    /** Colour multiplied with the texture, {@code 0xRRGGBB}, per quad. */
    final int[] color;
    /** Index into {@link #textures} per quad. */
    final int[] texture;
    /** Index into {@link #blocks} per quad. */
    final int[] block;
    final List<Texture> textures;

    private StructureScene(StructureTemplate.Size size, List<StructureTemplate.Block> blocks, float[] xyz, float[] uv,
                           int[] color, int[] texture, int[] block, List<Texture> textures) {
        this.size = size;
        this.blocks = blocks;
        this.xyz = xyz;
        this.uv = uv;
        this.color = color;
        this.texture = texture;
        this.block = block;
        this.textures = List.copyOf(textures);
    }

    /**
     * Meshes {@code structure} drawn with palette {@code palette}, only blocks at {@code maxY} or below (higher ones
     * are left out as if they were air, so a cut through the structure shows what is inside).
     */
    public static StructureScene of(StructureTemplate structure, int palette, int maxY, BlockLibrary library) {
        StructureTemplate.Size size = structure.size();
        List<StructureTemplate.Block> blocks = structure.blocks();
        // state of each position inside the structure, null for air or outside the cut
        StructureTemplate.BlockState[] grid = new StructureTemplate.BlockState[Math.max(0, size.x() * size.y() * size.z())];
        for (StructureTemplate.Block block : blocks) {
            int index = index(size, block.x(), block.y(), block.z());
            if (index >= 0 && block.y() <= maxY) {
                grid[index] = structure.stateOf(block, palette);
            }
        }
        Map<StructureTemplate.BlockState, Boolean> occludes = new HashMap<>();

        Builder builder = new Builder();
        for (int i = 0; i < blocks.size(); i++) {
            StructureTemplate.Block block = blocks.get(i);
            if (block.y() > maxY) {
                continue;
            }
            StructureTemplate.BlockState state = structure.stateOf(block, palette);
            if (state == null || state.isAir()) {
                continue;
            }
            BlockModels.BlockModel model = library.model(state);
            if (model == null) {
                continue;
            }
            for (Quad quad : model.quads()) {
                Direction cull = quad.cull();
                if (cull != null) {
                    int neighbour = index(size, block.x() + cull.dx, block.y() + cull.dy, block.z() + cull.dz);
                    StructureTemplate.BlockState next = neighbour < 0 ? null : grid[neighbour];
                    if (next != null && (occludes.computeIfAbsent(next, library::occludes)
                            || model.fullCube() && next.name().equals(state.name()))) {
                        continue;
                    }
                }
                builder.add(quad, block.x(), block.y(), block.z(), library.texture(quad.texture()), i);
            }
        }
        return builder.build(size, blocks);
    }

    private static int index(StructureTemplate.Size size, int x, int y, int z) {
        if (x < 0 || y < 0 || z < 0 || x >= size.x() || y >= size.y() || z >= size.z()) {
            return -1;
        }
        return (y * size.z() + z) * size.x() + x;
    }

    public StructureTemplate.Size size() {
        return size;
    }

    /** How many quads there are to draw. */
    public int quads() {
        return color.length;
    }

    /** The block a quad belongs to, by its index in the structure's block list (what {@link Rasterizer} picks). */
    public StructureTemplate.Block block(int index) {
        return index >= 0 && index < blocks.size() ? blocks.get(index) : null;
    }

    private static final class Builder {
        float[] xyz = new float[12 * 256];
        float[] uv = new float[8 * 256];
        int[] color = new int[256];
        int[] texture = new int[256];
        int[] block = new int[256];
        int count;
        final List<Texture> textures = new ArrayList<>();
        final Map<Texture, Integer> textureIndex = new HashMap<>();

        void add(Quad quad, int x, int y, int z, Texture image, int blockIndex) {
            if (count == color.length) {
                int grown = count * 2;
                xyz = Arrays.copyOf(xyz, grown * 12);
                uv = Arrays.copyOf(uv, grown * 8);
                color = Arrays.copyOf(color, grown);
                texture = Arrays.copyOf(texture, grown);
                block = Arrays.copyOf(block, grown);
            }
            float[] corners = quad.xyz();
            for (int i = 0; i < 12; i += 3) {
                xyz[count * 12 + i] = corners[i] + x;
                xyz[count * 12 + i + 1] = corners[i + 1] + y;
                xyz[count * 12 + i + 2] = corners[i + 2] + z;
            }
            System.arraycopy(quad.uv(), 0, uv, count * 8, 8);
            color[count] = quad.color();
            texture[count] = textureIndex.computeIfAbsent(image, key -> {
                textures.add(key);
                return textures.size() - 1;
            });
            block[count] = blockIndex;
            count++;
        }

        StructureScene build(StructureTemplate.Size size, List<StructureTemplate.Block> blocks) {
            return new StructureScene(size, blocks, Arrays.copyOf(xyz, count * 12), Arrays.copyOf(uv, count * 8),
                    Arrays.copyOf(color, count), Arrays.copyOf(texture, count), Arrays.copyOf(block, count), textures);
        }
    }
}
