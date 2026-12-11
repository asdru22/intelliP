/*
 * Test fixture: a stand-in with the same bytecode shape as the game or library class of the same name, so the readers
 * in com.asdrucorp.intellip.language.bytecode are tested without the server jar (no network in tests, ever).
 */
package net.minecraft.client.renderer.texture.atlas;

import net.minecraft.resources.FileToIdConverter;

/** Lists its folder with the converter's constructor, not {@code FileToIdConverter.json}, and parses elsewhere. */
public final class SpriteSourceList {

    private static final FileToIdConverter ATLAS_INFO_CONVERTER = new FileToIdConverter("atlases", ".json");

    static Object load(Object ops, Object json) {
        return SpriteSources.FILE_CODEC.parse(ops, json);
    }
}
