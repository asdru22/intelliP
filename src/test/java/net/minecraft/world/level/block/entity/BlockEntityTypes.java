/*
 * Test fixture: a stand-in with the same bytecode shape as the game or library class of the same name, so the readers
 * in com.asdrucorp.intellip.language.bytecode are tested without the server jar (no network in tests, ever).
 */
package net.minecraft.world.level.block.entity;

import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;

public class BlockEntityTypes {

    public static final BlockEntityType<ChestBlockEntity> CHEST = register("chest", ChestBlockEntity::new,
            Blocks.CHEST, Blocks.TRAPPED_CHEST);

    private static <T extends BlockEntity> BlockEntityType<T> register(String id,
                                                                     BlockEntityType.BlockEntitySupplier<T> supplier,
                                                                     Block... blocks) {
        return null;
    }
}
