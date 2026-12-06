/*
 * Test fixture: a stand-in with the same bytecode shape as the game or library class of the same name, so the readers
 * in com.asdrucorp.intellip.language.bytecode are tested without the server jar (no network in tests, ever).
 */
package net.minecraft.world.entity;

import net.minecraft.world.entity.monster.Weird;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.entity.player.Player;

public class EntityTypes {

    public static final EntityType<Zombie> ZOMBIE = register("zombie",
            EntityType.Builder.of(Zombie::new, "monster").sized(0.6f, 1.95f));
    public static final EntityType<Weird> WEIRD = register("weird",
            EntityType.Builder.of((type, level) -> new Weird(), "misc"));
    public static final EntityType<Player> PLAYER = register("player", EntityType.Builder.<Player>createNothing("misc"));

    private static <T extends Entity> EntityType<T> register(String id, EntityType.Builder<T> builder) {
        return null;
    }
}
