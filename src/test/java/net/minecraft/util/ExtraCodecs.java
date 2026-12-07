/*
 * Test fixture: a stand-in with the same bytecode shape as the game or library class of the same name, so the readers
 * in com.asdrucorp.intellip.language.bytecode are tested without the server jar (no network in tests, ever).
 */
package net.minecraft.util;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.MapCodec;

import java.util.Optional;
import java.util.function.Function;

public final class ExtraCodecs {

    public static final Codec<Integer> NON_NEGATIVE_INT = intRangeWithMessage(0, Integer.MAX_VALUE,
            value -> "Value must be non-negative: " + value);
    public static final Codec<Integer> POSITIVE_INT = intRangeWithMessage(1, Integer.MAX_VALUE,
            value -> "Value must be positive: " + value);
    public static final Codec<Float> NON_NEGATIVE_FLOAT = floatRangeMinInclusiveWithMessage(0.0F, Float.MAX_VALUE,
            value -> "Value must be non-negative: " + value);
    public static final Codec<Float> POSITIVE_FLOAT = floatRangeMinExclusiveWithMessage(0.0F, Float.MAX_VALUE,
            value -> "Value must be positive: " + value);

    /** Not in the game: a check written as an if statement, the failing branch first. */
    public static final Codec<Integer> AT_MOST_TEN = atMost(10);

    public static Codec<Integer> intRange(int min, int max) {
        return intRangeWithMessage(min, max, value -> "Value must be within range [" + min + ";" + max + "]: " + value);
    }

    private static Codec<Integer> intRangeWithMessage(int min, int max, Function<Integer, String> error) {
        return Codec.INT.validate(value -> value.compareTo(min) >= 0 && value.compareTo(max) <= 0
                ? DataResult.success(value) : DataResult.error(() -> error.apply(value)));
    }

    private static Codec<Float> floatRangeMinInclusiveWithMessage(float min, float max, Function<Float, String> error) {
        return Codec.FLOAT.validate(value -> value.compareTo(min) >= 0 && value.compareTo(max) <= 0
                ? DataResult.success(value) : DataResult.error(() -> error.apply(value)));
    }

    private static Codec<Float> floatRangeMinExclusiveWithMessage(float min, float max, Function<Float, String> error) {
        return Codec.FLOAT.validate(value -> value.compareTo(min) > 0 && value.compareTo(max) <= 0
                ? DataResult.success(value) : DataResult.error(() -> error.apply(value)));
    }

    /** Like the game's: a field always written, read through DataFixerUpper's static {@code Codec.optionalField}. */
    public static <A> MapCodec<A> optionalAlwaysPresentFieldOf(Codec<A> codec, String name,
                                                                                         A defaultValue) {
        return Codec.optionalField(name, codec, false).xmap(value -> value.orElse(defaultValue), Optional::of);
    }

    /** Written the other way round: the failing comparison first. */
    public static Codec<Integer> atMost(int max) {
        return Codec.INT.validate(value -> {
            if (value > max) {
                return DataResult.error(() -> "Too big: " + value);
            }
            return DataResult.success(value);
        });
    }

    public static final class LateBoundIdMapper<I, V> {

        public LateBoundIdMapper<I, V> put(I id, V value) {
            return this;
        }

        public Codec<I> codec(Codec<I> idCodec) {
            return idCodec;
        }
    }
}
