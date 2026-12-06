/*
 * Test fixture: a stand-in with the same bytecode shape as the game or library class of the same name, so the readers
 * in com.asdrucorp.intellip.language.bytecode are tested without the server jar (no network in tests, ever).
 */
package net.minecraft.world.entity;

import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;

public abstract class Mob extends Entity implements Leashable {

    private final ConversionTracker tracker = new ConversionTracker("InWaterTime");
    private boolean noAi;
    private int memories;

    @Override
    protected void readAdditionalSaveData(ValueInput input) {
        this.noAi = input.getBooleanOr("NoAI", false);
        this.readLeashData(input);
        EntityReference.read(input, "last_hurt_by_mob");
        input.child("Brain").ifPresent(brain -> this.memories = brain.getIntOr("memories", 0));
        this.tracker.readAdditionalSaveData(input);
    }

    @Override
    protected void addAdditionalSaveData(ValueOutput output) {
        output.putBoolean("NoAI", this.noAi);
    }
}
