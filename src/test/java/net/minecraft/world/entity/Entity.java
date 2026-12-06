/*
 * Test fixture: a stand-in with the same bytecode shape as the game or library class of the same name, so the readers
 * in com.asdrucorp.intellip.language.bytecode are tested without the server jar (no network in tests, ever).
 */
package net.minecraft.world.entity;

import com.mojang.serialization.Codec;
import net.minecraft.network.chat.ComponentSerialization;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;

import java.util.ArrayList;
import java.util.List;

public abstract class Entity {

    private final List<Entity> passengers = new ArrayList<>();
    private int fire;
    private String team;

    public void load(ValueInput input) {
        this.fire = input.getIntOr("Fire", 0);
        input.read("UUID", Codec.INT);
        input.read("CustomName", ComponentSerialization.CODEC);
        input.getString("Team").ifPresent(name -> this.team = name);
        this.readAdditionalSaveData(input);
    }

    public void saveWithoutId(ValueOutput output) {
        output.putInt("Fire", this.fire);
        output.putBoolean("OnGround", true);
        ValueOutput.ValueOutputList list = output.childrenList("Passengers");
        for (Entity passenger : this.passengers) {
            passenger.saveAsPassenger(list.addChild());
        }
        this.addAdditionalSaveData(output);
    }

    public boolean saveAsPassenger(ValueOutput output) {
        output.putString("id", "x");
        this.saveWithoutId(output);
        return true;
    }

    protected abstract void readAdditionalSaveData(ValueInput input);

    protected abstract void addAdditionalSaveData(ValueOutput output);
}
