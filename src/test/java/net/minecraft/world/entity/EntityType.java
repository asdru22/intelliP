/*
 * Test fixture: a stand-in with the same bytecode shape as the game or library class of the same name, so the readers
 * in com.asdrucorp.intellip.language.bytecode are tested without the server jar (no network in tests, ever).
 */
package net.minecraft.world.entity;

import net.minecraft.world.level.storage.ValueInput;

import java.util.Optional;

public class EntityType<T extends Entity> {

    public static Optional<Entity> create(ValueInput input) {
        return input.getString("id").map(id -> null);
    }

    public static Entity loadEntityRecursive(ValueInput input) {
        Entity entity = create(input).orElseThrow();
        entity.load(input);
        for (ValueInput passenger : input.childrenListOrEmpty("Passengers")) {
            loadEntityRecursive(passenger);
        }
        return entity;
    }

    public interface EntityFactory<T extends Entity> {
        T create(EntityType<T> type, Object level);
    }

    public static class Builder<T extends Entity> {

        public static <T extends Entity> Builder<T> of(EntityFactory<T> factory, Object category) {
            return new Builder<>();
        }

        public static <T extends Entity> Builder<T> createNothing(Object category) {
            return new Builder<>();
        }

        public Builder<T> sized(float width, float height) {
            return this;
        }
    }
}
