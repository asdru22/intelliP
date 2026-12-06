/*
 * Test fixture: a stand-in with the same bytecode shape as the game or library class of the same name, so the readers
 * in com.asdrucorp.intellip.language.bytecode are tested without the server jar (no network in tests, ever).
 */
package net.minecraft.network.chat.contents.data;

import com.mojang.serialization.MapCodec;
import net.minecraft.network.chat.ComponentSerialization;
import net.minecraft.util.ExtraCodecs;

public final class DataSources {

    public static final ExtraCodecs.LateBoundIdMapper<String, MapCodec<? extends DataSource>> ID_MAPPER =
            new ExtraCodecs.LateBoundIdMapper<>();
    public static final MapCodec<DataSource> CODEC =
            ComponentSerialization.createLegacyComponentMatcher(ID_MAPPER, source -> null, "source");

    static {
        ID_MAPPER.put("entity", EntityDataSource.MAP_CODEC);
        ID_MAPPER.put("storage", StorageDataSource.MAP_CODEC);
    }
}
