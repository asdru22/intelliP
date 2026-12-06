/*
 * Test fixture: a stand-in with the same bytecode shape as the game or library class of the same name, so the readers
 * in com.asdrucorp.intellip.language.bytecode are tested without the server jar (no network in tests, ever).
 */
package net.minecraft.world.level.levelgen.structure.templatesystem;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

public record TagMatchTest(String tag) {

    public static final Codec<TagMatchTest> CODEC = RecordCodecBuilder.create(i -> i.group(
            Codec.STRING.fieldOf("tag").forGetter(TagMatchTest::tag)));
}
