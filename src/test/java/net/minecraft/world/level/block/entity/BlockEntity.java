/*
 * Test fixture: a stand-in with the same bytecode shape as the game or library class of the same name, so the readers
 * in com.asdrucorp.intellip.language.bytecode are tested without the server jar (no network in tests, ever).
 */
package net.minecraft.world.level.block.entity;

import com.mojang.serialization.Codec;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.storage.TagValueOutput;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;

public abstract class BlockEntity {

    protected void loadAdditional(ValueInput input) {
    }

    public final void loadWithComponents(ValueInput input) {
        this.loadAdditional(input);
        input.read("components", Codec.STRING);
    }

    protected void saveAdditional(ValueOutput output) {
    }

    public final CompoundTag saveWithFullMetadata(HolderLookup.Provider registries) {
        TagValueOutput output = TagValueOutput.createWithContext(null, registries);
        output.putString("id", "x");
        this.saveAdditional(output);
        return output.buildResult();
    }
}
