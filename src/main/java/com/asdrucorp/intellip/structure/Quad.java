package com.asdrucorp.intellip.structure;

/**
 * One textured face of a block model, as the game bakes it: four corners seen from outside in the order top-left,
 * top-right, bottom-right, bottom-left of the texture region drawn on it, in block units (0 to 1 across a full block),
 * with the texture coordinates of each corner (0 to 1 across the texture).
 *
 * @param xyz     the corners, {@code x, y, z} four times
 * @param uv      the texture coordinates, {@code u, v} four times
 * @param texture the texture's resource location ({@code minecraft:block/stone}), or null when the model names none
 * @param color   multiplied with the texture: tint (grass, foliage, water) and directional shading, {@code 0xRRGGBB}
 * @param cull    the neighbour that hides this face when it is a full opaque block, or null
 */
public record Quad(float[] xyz, float[] uv, String texture, int color, Direction cull) {
}
