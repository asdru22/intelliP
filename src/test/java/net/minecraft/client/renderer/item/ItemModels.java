/*
 * Test fixture: a stand-in with the same bytecode shape as the game or library class of the same name, so the readers
 * in com.asdrucorp.intellip.language.bytecode are tested without the server jar (no network in tests, ever).
 */
package net.minecraft.client.renderer.item;

import com.mojang.serialization.Codec;
import net.minecraft.resources.Identifier;
import net.minecraft.util.ExtraCodecs;

public final class ItemModels {

    public static final ExtraCodecs.LateBoundIdMapper<Identifier, Object> ID_MAPPER = new ExtraCodecs.LateBoundIdMapper<>();
    public static final Codec<Object> CODEC = ID_MAPPER.codec(Identifier.CODEC).dispatch(model -> null, type -> null);

    public static void bootstrap() {
        ID_MAPPER.put(Identifier.withDefaultNamespace("model"), ModelWrapper.CODEC);
        ID_MAPPER.put(Identifier.withDefaultNamespace("empty"), Codec.STRING);
        ID_MAPPER.put(Identifier.withDefaultNamespace("select"), SelectItemModel.Unbaked.MAP_CODEC);
    }
}
