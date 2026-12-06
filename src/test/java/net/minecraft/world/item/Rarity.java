/*
 * Test fixture: a stand-in with the same bytecode shape as the game or library class of the same name, so the readers
 * in com.asdrucorp.intellip.language.bytecode are tested without the server jar (no network in tests, ever).
 */
package net.minecraft.world.item;

import com.mojang.serialization.Codec;
import net.minecraft.util.StringRepresentable;

public enum Rarity implements StringRepresentable {
    COMMON(0, "common"),
    UNCOMMON(1, "uncommon"),
    RARE(2, "rare"),
    EPIC(3, "epic");

    public static final Codec<Rarity> CODEC = StringRepresentable.fromEnum(Rarity::values);

    private final int id;
    private final String name;

    Rarity(int id, String name) {
        this.id = id;
        this.name = name;
    }

    @Override
    public String getSerializedName() {
        return name;
    }
}
