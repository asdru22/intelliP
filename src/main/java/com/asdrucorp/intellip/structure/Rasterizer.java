package com.asdrucorp.intellip.structure;

import java.util.Arrays;

/**
 * Draws a {@link StructureScene} into an ARGB picture, in plain Java (no graphics library): each quad split into two
 * triangles, textured with nearest-texel lookup (an orthographic camera keeps texture mapping affine, so this is
 * exact), hidden surfaces removed with a depth buffer, faces seen from behind skipped like the game does. Pixels with
 * alpha below one half are cut out (leaves, grass); textures with partly transparent pixels (glass, water) are drawn
 * last, back to front, blended. A second buffer records which block each pixel shows, for picking.
 *
 * <p>One instance per picture size; not thread-safe.
 */
public final class Rasterizer {

    private final int width;
    private final int height;
    private final int[] argb;
    /** Block index + 1 shown at each pixel; 0 for none. */
    private final int[] ids;
    private final float[] depth;

    public Rasterizer(int width, int height) {
        this.width = Math.max(1, width);
        this.height = Math.max(1, height);
        this.argb = new int[this.width * this.height];
        this.ids = new int[this.width * this.height];
        this.depth = new float[this.width * this.height];
    }

    public int width() {
        return width;
    }

    public int height() {
        return height;
    }

    /** The picture, row by row: {@code 0xAARRGGBB}. */
    public int[] pixels() {
        return argb;
    }

    /** The block (index in the structure's block list) drawn at a pixel, or -1. */
    public int blockAt(int x, int y) {
        if (x < 0 || y < 0 || x >= width || y >= height) {
            return -1;
        }
        return ids[y * width + x] - 1;
    }

    /**
     * Draws {@code scene} over {@code background}, then the structure's outline in {@code outline} (alpha 0 for none),
     * hidden where blocks are in front of it.
     */
    public void render(StructureScene scene, Camera camera, int background, int outline) {
        Arrays.fill(argb, background);
        Arrays.fill(ids, 0);
        Arrays.fill(depth, Float.NEGATIVE_INFINITY);
        Camera.Projection projection = camera.projection(width, height);
        int quads = scene.quads();
        float[] screen = new float[quads * 12];
        float[] xyz = scene.xyz;
        for (int q = 0; q < quads * 4; q++) {
            projection.project(xyz[q * 3], xyz[q * 3 + 1], xyz[q * 3 + 2], screen, q * 3);
        }
        int[] translucent = new int[quads];
        int translucentCount = 0;
        for (int q = 0; q < quads; q++) {
            if (!facing(screen, q)) {
                continue;
            }
            Texture texture = scene.textures.get(scene.texture[q]);
            if (texture.translucent()) {
                translucent[translucentCount++] = q;
            } else {
                drawQuad(scene, screen, q, texture, false);
            }
        }
        if (translucentCount > 0) {
            // back to front: smaller depth is farther
            Integer[] order = new Integer[translucentCount];
            float[] centre = new float[quads];
            for (int i = 0; i < translucentCount; i++) {
                int q = translucent[i];
                order[i] = q;
                centre[q] = (screen[q * 12 + 2] + screen[q * 12 + 5] + screen[q * 12 + 8] + screen[q * 12 + 11]) / 4;
            }
            Arrays.sort(order, (a, b) -> Float.compare(centre[a], centre[b]));
            for (int q : order) {
                drawQuad(scene, screen, q, scene.textures.get(scene.texture[q]), true);
            }
        }
        if (outline >>> 24 != 0) {
            outline(scene.size(), projection, outline);
        }
    }

    /** Whether quad {@code q} shows its front: its corners go clockwise on screen. */
    private static boolean facing(float[] s, int q) {
        int o = q * 12;
        float ax = s[o + 3] - s[o], ay = s[o + 4] - s[o + 1];
        float bx = s[o + 6] - s[o], by = s[o + 7] - s[o + 1];
        return ax * by - ay * bx > 0;
    }

    private void drawQuad(StructureScene scene, float[] s, int q, Texture texture, boolean blend) {
        int o = q * 12;
        int t = q * 8;
        float[] uv = scene.uv;
        int color = scene.color[q];
        int id = scene.block[q] + 1;
        triangle(s[o], s[o + 1], s[o + 2], uv[t], uv[t + 1],
                s[o + 3], s[o + 4], s[o + 5], uv[t + 2], uv[t + 3],
                s[o + 6], s[o + 7], s[o + 8], uv[t + 4], uv[t + 5], texture, color, id, blend);
        triangle(s[o], s[o + 1], s[o + 2], uv[t], uv[t + 1],
                s[o + 6], s[o + 7], s[o + 8], uv[t + 4], uv[t + 5],
                s[o + 9], s[o + 10], s[o + 11], uv[t + 6], uv[t + 7], texture, color, id, blend);
    }

    private void triangle(float x0, float y0, float z0, float u0, float v0,
                          float x1, float y1, float z1, float u1, float v1,
                          float x2, float y2, float z2, float u2, float v2,
                          Texture texture, int color, int id, boolean blend) {
        float area = (x1 - x0) * (y2 - y0) - (y1 - y0) * (x2 - x0);
        if (area <= 1e-6f) {
            return;
        }
        int minX = Math.max(0, (int) Math.floor(Math.min(x0, Math.min(x1, x2))));
        int maxX = Math.min(width - 1, (int) Math.ceil(Math.max(x0, Math.max(x1, x2))));
        int minY = Math.max(0, (int) Math.floor(Math.min(y0, Math.min(y1, y2))));
        int maxY = Math.min(height - 1, (int) Math.ceil(Math.max(y0, Math.max(y1, y2))));
        if (minX > maxX || minY > maxY) {
            return;
        }
        float inverse = 1 / area;
        // edge functions at the first pixel centre and their steps per pixel
        float px = minX + 0.5f, py = minY + 0.5f;
        float e0 = (x2 - x1) * (py - y1) - (y2 - y1) * (px - x1);
        float e1 = (x0 - x2) * (py - y2) - (y0 - y2) * (px - x2);
        float e2 = (x1 - x0) * (py - y0) - (y1 - y0) * (px - x0);
        float e0x = -(y2 - y1), e1x = -(y0 - y2), e2x = -(y1 - y0);
        float e0y = x2 - x1, e1y = x0 - x2, e2y = x1 - x0;
        int tw = texture.width(), th = texture.height();
        int[] texels = texture.argb();
        int cr = color >> 16 & 0xFF, cg = color >> 8 & 0xFF, cb = color & 0xFF;
        for (int y = minY; y <= maxY; y++) {
            float w0 = e0, w1 = e1, w2 = e2;
            int row = y * width;
            for (int x = minX; x <= maxX; x++) {
                if (w0 >= 0 && w1 >= 0 && w2 >= 0) {
                    float b0 = w0 * inverse, b1 = w1 * inverse, b2 = 1 - b0 - b1;
                    float z = b0 * z0 + b1 * z1 + b2 * z2;
                    int pixel = row + x;
                    if (z > depth[pixel]) {
                        float u = b0 * u0 + b1 * u1 + b2 * u2;
                        float v = b0 * v0 + b1 * v1 + b2 * v2;
                        int tx = Math.clamp((int) (u * tw), 0, tw - 1);
                        int ty = Math.clamp((int) (v * th), 0, th - 1);
                        int texel = texels[ty * tw + tx];
                        int alpha = texel >>> 24;
                        int r = (texel >> 16 & 0xFF) * cr / 255;
                        int g = (texel >> 8 & 0xFF) * cg / 255;
                        int b = (texel & 0xFF) * cb / 255;
                        if (!blend) {
                            if (alpha >= 128) {
                                argb[pixel] = 0xFF000000 | r << 16 | g << 8 | b;
                                depth[pixel] = z;
                                ids[pixel] = id;
                            }
                        } else if (alpha > 0) {
                            int under = argb[pixel];
                            int keep = 255 - alpha;
                            int nr = (r * alpha + (under >> 16 & 0xFF) * keep) / 255;
                            int ng = (g * alpha + (under >> 8 & 0xFF) * keep) / 255;
                            int nb = (b * alpha + (under & 0xFF) * keep) / 255;
                            argb[pixel] = 0xFF000000 | nr << 16 | ng << 8 | nb;
                            if (ids[pixel] == 0 || alpha >= 128) {
                                ids[pixel] = id;
                            }
                        }
                    }
                }
                w0 += e0x;
                w1 += e1x;
                w2 += e2x;
            }
            e0 += e0y;
            e1 += e1y;
            e2 += e2y;
        }
    }

    /** The structure's bounding box as lines, hidden behind blocks. */
    private void outline(StructureTemplate.Size size, Camera.Projection projection, int color) {
        float[] corners = new float[24];
        for (int i = 0; i < 8; i++) {
            projection.project((i & 1) * size.x(), (i >> 1 & 1) * size.y(), (i >> 2 & 1) * size.z(), corners, i * 3);
        }
        int[][] edges = {{0, 1}, {2, 3}, {4, 5}, {6, 7}, {0, 2}, {1, 3}, {4, 6}, {5, 7}, {0, 4}, {1, 5}, {2, 6}, {3, 7}};
        for (int[] edge : edges) {
            line(corners, edge[0] * 3, edge[1] * 3, color);
        }
    }

    private void line(float[] c, int a, int b, int color) {
        float x0 = c[a], y0 = c[a + 1], z0 = c[a + 2];
        float x1 = c[b], y1 = c[b + 1], z1 = c[b + 2];
        int steps = (int) Math.ceil(Math.max(Math.abs(x1 - x0), Math.abs(y1 - y0)));
        if (steps > 20_000) {
            return;
        }
        int alpha = color >>> 24;
        for (int i = 0; i <= steps; i++) {
            float f = steps == 0 ? 0 : (float) i / steps;
            int x = (int) (x0 + (x1 - x0) * f);
            int y = (int) (y0 + (y1 - y0) * f);
            if (x < 0 || y < 0 || x >= width || y >= height) {
                continue;
            }
            int pixel = y * width + x;
            float z = z0 + (z1 - z0) * f;
            if (z + 0.01f >= depth[pixel]) {
                int under = argb[pixel];
                int keep = 255 - alpha;
                int r = ((color >> 16 & 0xFF) * alpha + (under >> 16 & 0xFF) * keep) / 255;
                int g = ((color >> 8 & 0xFF) * alpha + (under >> 8 & 0xFF) * keep) / 255;
                int bl = ((color & 0xFF) * alpha + (under & 0xFF) * keep) / 255;
                argb[pixel] = 0xFF000000 | r << 16 | g << 8 | bl;
            }
        }
    }
}
