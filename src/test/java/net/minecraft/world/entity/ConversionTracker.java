/*
 * Test fixture: a stand-in with the same bytecode shape as the game or library class of the same name, so the readers
 * in com.asdrucorp.intellip.language.bytecode are tested without the server jar (no network in tests, ever).
 */
package net.minecraft.world.entity;

import net.minecraft.world.level.storage.ValueInput;

public class ConversionTracker {

    private final String timeTag;
    private int time;

    public ConversionTracker(String timeTag) {
        this.timeTag = timeTag;
    }

    public void readAdditionalSaveData(ValueInput input) {
        this.time = input.getIntOr(this.timeTag, -1);
    }
}
