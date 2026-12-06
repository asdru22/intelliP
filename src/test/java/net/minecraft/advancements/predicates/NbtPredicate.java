/*
 * Test fixture: a stand-in with the same bytecode shape as the game or library class of the same name, so the readers
 * in com.asdrucorp.intellip.language.bytecode are tested without the server jar (no network in tests, ever).
 */
package net.minecraft.advancements.predicates;

import com.mojang.serialization.Codec;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.storage.TagValueOutput;

public class NbtPredicate {

    public static CompoundTag getEntityTagToCompare(Entity entity) {
        TagValueOutput output = TagValueOutput.createWithContext(null, null);
        entity.saveWithoutId(output);
        if (entity instanceof Player) {
            output.store("SelectedItem", Codec.STRING, "");
        }
        return output.buildResult();
    }
}
