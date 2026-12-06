/*
 * Test fixture: a stand-in with the same bytecode shape as the game or library class of the same name, so the readers
 * in com.asdrucorp.intellip.language.bytecode are tested without the server jar (no network in tests, ever).
 */
package net.minecraft.world.entity.monster;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;

/** Reads a key it computes and hands its input to an interface: the IDE cannot know all its keys. */
public class Weird extends Entity {

    private Reader reader;

    public interface Reader {
        void read(ValueInput input);
    }

    @Override
    protected void readAdditionalSaveData(ValueInput input) {
        input.getIntOr("Known", 0);
        input.getIntOr(String.valueOf(System.nanoTime()), 0);
        this.reader.read(input);
    }

    @Override
    protected void addAdditionalSaveData(ValueOutput output) {
    }
}
