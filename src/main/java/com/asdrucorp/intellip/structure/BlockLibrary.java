package com.asdrucorp.intellip.structure;

import com.asdrucorp.intellip.pixelart.PngCodec;

import java.io.IOException;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/**
 * The models of a set of block states and the textures they use, read once (resource packs and client jar are only
 * needed while loading) so a structure can be meshed again, for another palette or layer, without reading anything.
 * Immutable.
 */
public final class BlockLibrary {

    private final Map<String, BlockModels.BlockModel> models;
    private final Map<String, Texture> textures;

    private BlockLibrary(Map<String, BlockModels.BlockModel> models, Map<String, Texture> textures) {
        this.models = Map.copyOf(models);
        this.textures = Map.copyOf(textures);
    }

    /**
     * Reads the models of {@code states} and their textures ({@code assets/<ns>/textures/<path>.png}) from
     * {@code assets}. A texture that is missing or cannot be decoded draws as {@link Texture#MISSING}.
     */
    public static BlockLibrary load(Collection<StructureTemplate.BlockState> states, AssetSource assets, PngCodec codec) {
        BlockModels resolver = new BlockModels(assets);
        Map<String, BlockModels.BlockModel> models = new LinkedHashMap<>();
        Set<String> wanted = new LinkedHashSet<>();
        for (StructureTemplate.BlockState state : states) {
            BlockModels.BlockModel model = models.computeIfAbsent(state.toString(), _ -> resolver.of(state));
            wanted.addAll(model.textures());
        }
        Map<String, Texture> textures = new HashMap<>();
        for (String location : wanted) {
            String path = "assets/" + BlockModels.namespace(location) + "/textures/" + BlockModels.path(location) + ".png";
            try {
                byte[] png = assets.read(path);
                if (png != null) {
                    textures.put(location, Texture.of(codec.decode(png)));
                }
            } catch (IOException | RuntimeException e) {
                // drawn as missing
            }
        }
        return new BlockLibrary(models, textures);
    }

    /** What {@code state} draws, or null when it was not loaded. */
    public BlockModels.BlockModel model(StructureTemplate.BlockState state) {
        return models.get(state.toString());
    }

    /** The texture at {@code location}, {@link Texture#MISSING} when there is none. */
    public Texture texture(String location) {
        return location == null ? Texture.MISSING : textures.getOrDefault(location, Texture.MISSING);
    }

    /** Whether {@code state}'s model is a full block of opaque textures: it hides the faces of blocks touching it. */
    public boolean occludes(StructureTemplate.BlockState state) {
        BlockModels.BlockModel model = model(state);
        if (model == null || !model.fullCube()) {
            return false;
        }
        for (Quad quad : model.quads()) {
            if (!texture(quad.texture()).opaque()) {
                return false;
            }
        }
        return true;
    }

    /** How many block states could not be drawn from a model (no block state file or model). */
    public long missing() {
        return models.values().stream().filter(BlockModels.BlockModel::missing).count();
    }
}
