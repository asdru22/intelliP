/*
 * Test fixture: a stand-in with the same bytecode shape as the game or library class of the same name, so the readers
 * in com.asdrucorp.intellip.language.bytecode are tested without the server jar (no network in tests, ever).
 */
package net.minecraft.client.renderer.item;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

public record ClientItem(Object model) {

    public static final Codec<ClientItem> CODEC = RecordCodecBuilder.create(i -> i.group(
            ItemModels.CODEC.fieldOf("model").forGetter(ClientItem::model)));
}
