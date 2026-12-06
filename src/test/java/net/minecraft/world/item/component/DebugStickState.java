/*
 * Test fixture: a stand-in with the same bytecode shape as the game or library class of the same name, so the readers
 * in com.asdrucorp.intellip.language.bytecode are tested without the server jar (no network in tests, ever).
 */
package net.minecraft.world.item.component;

import com.mojang.serialization.Codec;
import java.util.Map;
import net.minecraft.core.registries.BuiltInRegistries;

/** Keyed by a registry's entries, every value read by one codec whatever the key (the game's: block → property name). */
public record DebugStickState(Map<Object, String> properties) {

    public static final Codec<Map<Object, String>> CODEC = Codec.dispatchedMap(
            BuiltInRegistries.RULE_TEST.byNameCodec(), key -> Codec.STRING);
}
