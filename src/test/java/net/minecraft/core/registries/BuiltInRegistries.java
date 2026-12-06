/*
 * Test fixture: a stand-in with the same bytecode shape as the game or library class of the same name, so the readers
 * in com.asdrucorp.intellip.language.bytecode are tested without the server jar (no network in tests, ever).
 */
package net.minecraft.core.registries;

import net.minecraft.core.Registry;
import net.minecraft.core.WritableRegistry;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.provider.IntProviderTypes;
import net.minecraft.world.provider.LoopedTypes;
import net.minecraft.world.provider.ProviderTypes;

public final class BuiltInRegistries {

    public interface Bootstrap<T> {
        Object run(Registry<T> registry);
    }

    public static final Registry<Object> PROVIDER_TYPE = registerSimple(Registries.PROVIDER_TYPE, ProviderTypes::bootstrap);

    /** 26.4: {@code BuiltinRegistryBuilder.registerSimple(key, Types::bootstrap)}, the bootstrap taking a WritableRegistry. */
    public interface RegistryBootstrap<T> {
        void run(WritableRegistry<T> registry);
    }

    public static final Registry<Object> INT_PROVIDER_TYPE = registerBuilt(Registries.INT_PROVIDER_TYPE,
            IntProviderTypes::bootstrap);

    public static final Registry<Object> LOOPED_TYPE = registerSimple(Registries.LOOPED_TYPE, LoopedTypes::bootstrap);

    public static final Registry<Object> ACTION_TYPE = registerSimple(Registries.ACTION_TYPE, LoopedTypes::actions);

    public static final Registry<Object> RULE_TEST = registerSimple(Registries.RULE_TEST, registry -> null);

    private static <T> Registry<T> registerBuilt(ResourceKey<Object> key, RegistryBootstrap<T> bootstrap) {
        return new Registry<>() { };
    }

    private static <T> Registry<T> registerSimple(ResourceKey<Object> key, Bootstrap<T> bootstrap) {
        return new Registry<>() { };
    }
}
