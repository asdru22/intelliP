package com.asdrucorp.intellip.pixelart;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.OptionalInt;

/**
 * Color math on non-premultiplied ARGB ints: channels, HSV and HSL conversions, hex text, compositing and the shade
 * ramps pixel artists use (darker shades lean toward blue, lighter ones toward yellow).
 */
public final class Colors {

    /** A color in HSV: hue in degrees {@code [0, 360)}, saturation and value in {@code [0, 1]}. */
    public record Hsv(double hue, double saturation, double value) {
    }

    /** A color in HSL: hue in degrees {@code [0, 360)}, saturation and lightness in {@code [0, 1]}. */
    public record Hsl(double hue, double saturation, double lightness) {
    }

    /** Fully transparent. */
    public static final int TRANSPARENT = 0;

    private Colors() {
    }

    public static int argb(int alpha, int red, int green, int blue) {
        return clamp(alpha) << 24 | clamp(red) << 16 | clamp(green) << 8 | clamp(blue);
    }

    public static int alpha(int argb) {
        return argb >>> 24;
    }

    public static int red(int argb) {
        return argb >> 16 & 0xFF;
    }

    public static int green(int argb) {
        return argb >> 8 & 0xFF;
    }

    public static int blue(int argb) {
        return argb & 0xFF;
    }

    /** {@code argb} with its alpha replaced. */
    public static int withAlpha(int argb, int alpha) {
        return clamp(alpha) << 24 | argb & 0xFFFFFF;
    }

    private static int clamp(int channel) {
        return Math.clamp(channel, 0, 255);
    }

    public static Hsv toHsv(int argb) {
        double r = red(argb) / 255.0;
        double g = green(argb) / 255.0;
        double b = blue(argb) / 255.0;
        double max = Math.max(r, Math.max(g, b));
        double min = Math.min(r, Math.min(g, b));
        double delta = max - min;
        return new Hsv(hue(r, g, b, max, delta), max == 0 ? 0 : delta / max, max);
    }

    public static int fromHsv(Hsv hsv, int alpha) {
        double h = normalizeHue(hsv.hue()) / 60;
        double s = Math.clamp(hsv.saturation(), 0, 1);
        double v = Math.clamp(hsv.value(), 0, 1);
        double c = v * s;
        double x = c * (1 - Math.abs(h % 2 - 1));
        return fromChroma(h, c, x, v - c, alpha);
    }

    public static Hsl toHsl(int argb) {
        double r = red(argb) / 255.0;
        double g = green(argb) / 255.0;
        double b = blue(argb) / 255.0;
        double max = Math.max(r, Math.max(g, b));
        double min = Math.min(r, Math.min(g, b));
        double delta = max - min;
        double lightness = (max + min) / 2;
        double saturation = delta == 0 ? 0 : delta / (1 - Math.abs(2 * lightness - 1));
        return new Hsl(hue(r, g, b, max, delta), Math.clamp(saturation, 0, 1), lightness);
    }

    public static int fromHsl(Hsl hsl, int alpha) {
        double h = normalizeHue(hsl.hue()) / 60;
        double s = Math.clamp(hsl.saturation(), 0, 1);
        double l = Math.clamp(hsl.lightness(), 0, 1);
        double c = (1 - Math.abs(2 * l - 1)) * s;
        double x = c * (1 - Math.abs(h % 2 - 1));
        return fromChroma(h, c, x, l - c / 2, alpha);
    }

    private static double hue(double r, double g, double b, double max, double delta) {
        if (delta == 0) {
            return 0;
        }
        double hue;
        if (max == r) {
            hue = (g - b) / delta % 6;
        } else if (max == g) {
            hue = (b - r) / delta + 2;
        } else {
            hue = (r - g) / delta + 4;
        }
        return normalizeHue(hue * 60);
    }

    private static int fromChroma(double h, double c, double x, double m, int alpha) {
        double r;
        double g;
        double b;
        switch ((int) Math.floor(h) % 6) {
            case 0 -> { r = c; g = x; b = 0; }
            case 1 -> { r = x; g = c; b = 0; }
            case 2 -> { r = 0; g = c; b = x; }
            case 3 -> { r = 0; g = x; b = c; }
            case 4 -> { r = x; g = 0; b = c; }
            default -> { r = c; g = 0; b = x; }
        }
        return argb(alpha, (int) Math.round((r + m) * 255), (int) Math.round((g + m) * 255),
                (int) Math.round((b + m) * 255));
    }

    /** {@code hue} in degrees, brought into {@code [0, 360)}. */
    public static double normalizeHue(double hue) {
        double h = hue % 360;
        return h < 0 ? h + 360 : h;
    }

    /** {@code #RRGGBB} for opaque colors, else {@code #AARRGGBB}; upper case. */
    public static String hex(int argb) {
        return alpha(argb) == 255
                ? String.format(Locale.ROOT, "#%06X", argb & 0xFFFFFF)
                : String.format(Locale.ROOT, "#%08X", argb);
    }

    /**
     * Reads {@code RGB}, {@code RRGGBB} or {@code AARRGGBB}, with or without a leading {@code #}; missing alpha is
     * opaque. Empty for anything else.
     */
    public static OptionalInt parseHex(String text) {
        String digits = text.strip();
        if (digits.startsWith("#")) {
            digits = digits.substring(1);
        }
        if (!digits.matches("[0-9a-fA-F]+")) {
            return OptionalInt.empty();
        }
        return switch (digits.length()) {
            case 3 -> {
                int value = Integer.parseInt(digits, 16);
                int r = value >> 8 & 0xF;
                int g = value >> 4 & 0xF;
                int b = value & 0xF;
                yield OptionalInt.of(argb(255, r * 17, g * 17, b * 17));
            }
            case 6 -> OptionalInt.of(0xFF000000 | Integer.parseInt(digits, 16));
            case 8 -> OptionalInt.of((int) Long.parseLong(digits, 16));
            default -> OptionalInt.empty();
        };
    }

    /**
     * {@code source} drawn over {@code destination} at {@code opacity} (0–255), like a layer over the ones below it
     * ("normal" blending).
     */
    public static int over(int destination, int source, int opacity) {
        int sa = alpha(source) * Math.clamp(opacity, 0, 255) / 255;
        if (sa == 0) {
            return destination;
        }
        int da = alpha(destination);
        if (sa == 255 || da == 0) {
            return withAlpha(source, sa);
        }
        int outA = sa + da * (255 - sa) / 255;
        int r = (red(source) * sa + red(destination) * da * (255 - sa) / 255) / outA;
        int g = (green(source) * sa + green(destination) * da * (255 - sa) / 255) / outA;
        int b = (blue(source) * sa + blue(destination) * da * (255 - sa) / 255) / outA;
        return argb(outA, r, g, b);
    }

    /**
     * A shade ramp around {@code argb}: {@code steps} darker shades, the color itself, then {@code steps} lighter ones,
     * dark to light. Darker shades turn toward blue and gain saturation, lighter ones turn toward yellow and lose some,
     * the way pixel artists shift hue instead of only mixing black and white. Alpha is kept.
     */
    public static List<Integer> shades(int argb, int steps) {
        Hsv base = toHsv(argb);
        List<Integer> ramp = new ArrayList<>(2 * steps + 1);
        for (int i = -steps; i <= steps; i++) {
            if (i == 0) {
                ramp.add(argb);
                continue;
            }
            double t = (double) i / (steps + 1);
            // Grays stay gray: the hue shift and the saturation boost fade out as saturation goes to 0.
            double colorful = Math.min(1, base.saturation() * 4);
            double hue = shiftHue(base.hue(), t > 0 ? 60 : 240, Math.abs(t) * 24 * colorful);
            double saturation = t > 0
                    ? base.saturation() * (1 - 0.45 * t)
                    : base.saturation() + (1 - base.saturation()) * 0.25 * -t * colorful;
            double value = t > 0
                    ? base.value() + (1 - base.value()) * t
                    : base.value() * (1 + 0.85 * t);
            ramp.add(fromHsv(new Hsv(hue, saturation, value), alpha(argb)));
        }
        return ramp;
    }

    /** Moves {@code hue} up to {@code degrees} toward {@code target} the short way round, never past it. */
    private static double shiftHue(double hue, double target, double degrees) {
        double difference = normalizeHue(target - hue);
        if (difference > 180) {
            difference -= 360;
        }
        double step = Math.min(degrees, Math.abs(difference));
        return normalizeHue(hue + Math.signum(difference) * step);
    }

    /** Relative luminance-like lightness in {@code [0, 1]}, for sorting and for picking a readable text color. */
    public static double luma(int argb) {
        return (0.299 * red(argb) + 0.587 * green(argb) + 0.114 * blue(argb)) / 255;
    }
}
