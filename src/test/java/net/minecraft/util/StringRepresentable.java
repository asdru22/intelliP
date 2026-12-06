/*
 * Test fixture: a stand-in with the same bytecode shape as the game or library class of the same name, so the readers
 * in com.asdrucorp.intellip.language.bytecode are tested without the server jar (no network in tests, ever).
 */
package net.minecraft.util;

import com.mojang.serialization.Codec;

import java.util.function.Function;
import java.util.function.Supplier;

public interface StringRepresentable {

    String getSerializedName();

    static <E extends Enum<E> & StringRepresentable> EnumCodec<E> fromEnum(Supplier<E[]> values) {
        return fromEnumWithMapping(values, name -> name);
    }

    static <E extends Enum<E> & StringRepresentable> EnumCodec<E> fromEnumWithMapping(Supplier<E[]> values,
                                                                                      Function<String, String> keys) {
        E[] enums = values.get();
        return new EnumCodec<>(enums, keys);
    }

    class EnumCodec<E extends Enum<E> & StringRepresentable> implements Codec<E> {

        EnumCodec(E[] values, Function<String, String> keys) {
        }
    }
}
