/*
 * Test fixture: a stand-in with the same bytecode shape as the game or library class of the same name, so the readers
 * in com.asdrucorp.intellip.language.bytecode are tested without the server jar (no network in tests, ever).
 */
package net.minecraft.client.resources.model;

import net.minecraft.client.renderer.item.ClientItem;
import net.minecraft.resources.FileToIdConverter;

public final class ClientItemInfoLoader {

    private static final FileToIdConverter LISTER = FileToIdConverter.json("items");

    static Object load(Object ops, Object json) {
        return ClientItem.CODEC.parse(ops, json);
    }
}
