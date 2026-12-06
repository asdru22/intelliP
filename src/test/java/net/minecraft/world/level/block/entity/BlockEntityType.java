/*
 * Test fixture: a stand-in with the same bytecode shape as the game or library class of the same name, so the readers
 * in com.asdrucorp.intellip.language.bytecode are tested without the server jar (no network in tests, ever).
 */
package net.minecraft.world.level.block.entity;

public class BlockEntityType<T extends BlockEntity> {

    public interface BlockEntitySupplier<T extends BlockEntity> {
        T create(Object pos, Object state);
    }
}
