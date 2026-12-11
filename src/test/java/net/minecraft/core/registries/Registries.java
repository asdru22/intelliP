/*
 * Test fixture: a stand-in with the same bytecode shape as the game or library class of the same name, so the readers
 * in com.asdrucorp.intellip.language.bytecode are tested without the server jar (no network in tests, ever).
 */
package net.minecraft.core.registries;

import net.minecraft.resources.ResourceKey;

public final class Registries {

    public static final ResourceKey<Object> ADVANCEMENT = ResourceKey.createRegistryKey("advancement");
    public static final ResourceKey<Object> PREDICATE = ResourceKey.createRegistryKey("predicate");
    public static final ResourceKey<Object> LOOT_TABLE = ResourceKey.createRegistryKey("loot_table");
    public static final ResourceKey<Object> ITEM_MODIFIER = ResourceKey.createRegistryKey("item_modifier");
    public static final ResourceKey<Object> RECIPE = ResourceKey.createRegistryKey("recipe");
    public static final ResourceKey<Object> SLOT_SOURCE = ResourceKey.createRegistryKey("slot_source");
    public static final ResourceKey<Object> PROVIDER_TYPE = ResourceKey.createRegistryKey("float_provider_type");
    public static final ResourceKey<Object> INT_PROVIDER_TYPE = ResourceKey.createRegistryKey("int_provider_type");
    public static final ResourceKey<Object> LOOPED_TYPE = ResourceKey.createRegistryKey("looped_type");
    public static final ResourceKey<Object> ACTION_TYPE = ResourceKey.createRegistryKey("action_type");
    public static final ResourceKey<Object> RULE_TEST = ResourceKey.createRegistryKey("rule_test");
    public static final ResourceKey<Object> CONTEXT_INT_PROVIDER = ResourceKey.createRegistryKey("context_int_provider");
}
