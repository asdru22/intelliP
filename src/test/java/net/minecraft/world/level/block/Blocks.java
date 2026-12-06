/*
 * Test fixture: a stand-in with the same bytecode shape as the game or library class of the same name, so the readers
 * in com.asdrucorp.intellip.language.bytecode are tested without the server jar (no network in tests, ever).
 */
package net.minecraft.world.level.block;

public class Blocks {

    public static final Block CHEST = register("chest");
    public static final Block TRAPPED_CHEST = register("trapped_chest");

    private static Block register(String id) {
        return new Block();
    }
}
