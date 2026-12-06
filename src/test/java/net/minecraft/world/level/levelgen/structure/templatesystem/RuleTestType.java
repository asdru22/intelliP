/*
 * Test fixture: a stand-in with the same bytecode shape as the game or library class of the same name, so the readers
 * in com.asdrucorp.intellip.language.bytecode are tested without the server jar (no network in tests, ever).
 */
package net.minecraft.world.level.levelgen.structure.templatesystem;

import com.mojang.serialization.Codec;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;

/** 26.3 shape: each type is a lambda handing back the codec its register helper captured. */
public interface RuleTestType<P> {

    RuleTestType<TagMatchTest> TAG_TEST = register("tag_match", TagMatchTest.CODEC);

    Codec<P> codec();

    static <P> RuleTestType<P> register(String name, Codec<P> codec) {
        return Registry.register(BuiltInRegistries.RULE_TEST, name, (RuleTestType<P>) () -> codec);
    }
}
