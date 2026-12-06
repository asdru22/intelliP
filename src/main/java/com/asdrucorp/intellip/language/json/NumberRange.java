package com.asdrucorp.intellip.language.json;

/**
 * The numbers a codec accepts, read from the game's code: the primitive it reads ({@code Codec.INT} is an integer,
 * {@code Codec.FLOAT} is not) and the bounds it checks ({@code Codec.intRange(0, 255)},
 * {@code ExtraCodecs.POSITIVE_INT}, {@code ExtraCodecs.NON_NEGATIVE_FLOAT}). A bound at the primitive's own limit
 * ({@code Integer.MAX_VALUE}, {@code Float.MAX_VALUE}) is no bound worth showing, so it is left out.
 *
 * @param integer whether the codec reads a whole number; the game truncates others, so this is only shown
 * @param min     the lowest value, or null
 * @param max     the highest value, or null
 */
public record NumberRange(boolean integer, Double min, boolean minExclusive, Double max, boolean maxExclusive) {

    public static final NumberRange INTEGER = new NumberRange(true, null, false, null, false);
    public static final NumberRange DECIMAL = new NumberRange(false, null, false, null, false);

    public NumberRange {
        if (min != null && isLimit(min)) {
            min = null;
            minExclusive = false;
        }
        if (max != null && isLimit(max)) {
            max = null;
            maxExclusive = false;
        }
    }

    /** {@code Integer.MAX_VALUE}, {@code Long.MIN_VALUE}, {@code Float.MAX_VALUE} …: the primitive's own limit. */
    private static boolean isLimit(double value) {
        return Math.abs(value) >= Integer.MAX_VALUE;
    }

    /** Whether the range checks anything beyond the primitive. */
    public boolean bounded() {
        return min != null || max != null;
    }

    /** Whether {@code value} is inside the bounds. */
    public boolean contains(double value) {
        if (Double.isNaN(value)) {
            return true;
        }
        if (min != null && (minExclusive ? value <= min : value < min)) {
            return false;
        }
        return max == null || (maxExclusive ? value < max : value <= max);
    }

    /** The message for a number the game rejects: {@code Value 300 is out of range: expected int 0..255}. */
    public String outOfRange(String written) {
        return "Value " + written + " is out of range: expected " + describe();
    }

    /** {@code int 0..255}, {@code int ≥ 1}, {@code float > 0}, {@code float}: for completion details and messages. */
    public String describe() {
        String kind = integer ? "int" : "float";
        return bounded() ? kind + " " + bounds() : kind;
    }

    /** {@code 0..255}, {@code ≥ 1}, {@code > 0}, {@code 0..<1}; empty when unbounded. */
    public String bounds() {
        if (min != null && max != null && !minExclusive) {
            return format(min) + (maxExclusive ? "..<" : "..") + format(max);
        }
        if (min != null && max != null) {
            return "> " + format(min) + (maxExclusive ? " and < " : " and ≤ ") + format(max);
        }
        if (min != null) {
            return (minExclusive ? "> " : "≥ ") + format(min);
        }
        if (max != null) {
            return (maxExclusive ? "< " : "≤ ") + format(max);
        }
        return "";
    }

    private static String format(double value) {
        if (value == Math.rint(value) && Math.abs(value) < 1e15) {
            return Long.toString((long) value);
        }
        String text = Float.toString((float) value);
        return text.endsWith(".0") ? text.substring(0, text.length() - 2) : text;
    }
}
