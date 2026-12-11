/*
 * Test fixture: a stand-in with the same bytecode shape as the game or library class of the same name, so the readers
 * in com.asdrucorp.intellip.language.bytecode are tested without the server jar (no network in tests, ever).
 */
package net.minecraft.commands.arguments.selector.options;

import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;

import java.util.function.Predicate;

public final class EntitySelectorOptions {

    public interface Modifier {
        void handle(Object parser);
    }

    private static void register(String name, Modifier modifier, Predicate<Object> canUse, Object description) {
    }

    public static void bootstrap() {
        register("limit", parser -> { }, parser -> true, "argument.entity.options.limit.description");
        register("predicate", parser -> {
            ResourceKey<Object> key = ResourceKey.create(Registries.PREDICATE, parser);
        }, parser -> true, "argument.entity.options.predicate.description");
        register("advancements", parser -> { }, parser -> true, "argument.entity.options.advancements.description");
    }
}
