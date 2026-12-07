/*
 * Test fixture: a stand-in with the same bytecode shape as the game or library class of the same name, so the readers
 * in com.asdrucorp.intellip.language.bytecode are tested without the server jar (no network in tests, ever).
 */
package net.minecraft.world.level.block.entity;

import com.mojang.serialization.Codec;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.minecraft.world.provider.ProviderMap;

import java.util.List;

public class ChestBlockEntity extends BlockEntity {

    public ChestBlockEntity(Object pos, Object state) {
    }

    @Override
    protected void loadAdditional(ValueInput input) {
        super.loadAdditional(input);
        input.listOrEmpty("Items", Codec.STRING);
        input.read("LootTable", Codec.STRING);
        input.read("lock", ProviderMap.CODEC);
    }

    @Override
    protected void saveAdditional(ValueOutput output) {
        output.store("Items", Codec.STRING.listOf(), List.of());
    }
}
