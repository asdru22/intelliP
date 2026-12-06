/*
 * Test fixture: a stand-in with the same bytecode shape as the game or library class of the same name, so the readers
 * in com.asdrucorp.intellip.language.bytecode are tested without the server jar (no network in tests, ever).
 */
package net.minecraft.world.item;

public enum SwingAnimationType {
    NONE("none"),
    WHACK("whack"),
    STAB("stab");

    private final String name;

    SwingAnimationType(String name) {
        this.name = name;
    }

    public String serializedName() {
        return name;
    }
}
