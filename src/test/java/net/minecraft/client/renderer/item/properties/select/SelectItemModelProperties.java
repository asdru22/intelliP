/*
 * Test fixture: a stand-in with the same bytecode shape as the game or library class of the same name, so the readers
 * in com.asdrucorp.intellip.language.bytecode are tested without the server jar (no network in tests, ever).
 */
package net.minecraft.client.renderer.item.properties.select;

import com.mojang.serialization.Codec;
import net.minecraft.resources.Identifier;
import net.minecraft.util.ExtraCodecs;

public final class SelectItemModelProperties {

    private static final ExtraCodecs.LateBoundIdMapper<Identifier, Object> ID_MAPPER = new ExtraCodecs.LateBoundIdMapper<>();
    public static final Codec<Identifier> CODEC = ID_MAPPER.codec(Identifier.CODEC);

    public static void bootstrap() {
        ID_MAPPER.put(Identifier.withDefaultNamespace("main_hand"), MainHand.TYPE);
    }
}
