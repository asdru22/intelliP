package com.asdrucorp.intellip.pixelart;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

class ColorsTest {

    @Test
    void hsvRoundTripsEveryChannelCombination() {
        for (int r = 0; r < 256; r += 17) {
            for (int g = 0; g < 256; g += 17) {
                for (int b = 0; b < 256; b += 17) {
                    int color = Colors.argb(200, r, g, b);
                    assertThat(Colors.fromHsv(Colors.toHsv(color), 200)).isEqualTo(color);
                    assertThat(Colors.fromHsl(Colors.toHsl(color), 200)).isEqualTo(color);
                }
            }
        }
    }

    @Test
    void knownHsvAndHslValues() {
        Colors.Hsv orange = Colors.toHsv(0xFFCC7832);
        assertThat(orange.hue()).isCloseTo(27.27, within(0.01));
        assertThat(orange.saturation()).isCloseTo(0.755, within(0.001));
        assertThat(orange.value()).isCloseTo(0.8, within(0.001));
        assertThat(Colors.fromHsv(new Colors.Hsv(120, 1, 1), 255)).isEqualTo(0xFF00FF00);
        assertThat(Colors.fromHsl(new Colors.Hsl(240, 1, 0.5), 255)).isEqualTo(0xFF0000FF);
        assertThat(Colors.toHsl(0xFF808080).saturation()).isZero();
    }

    @Test
    void hexIsShortForOpaqueColorsAndReadsEveryForm() {
        assertThat(Colors.hex(0xFFCC7832)).isEqualTo("#CC7832");
        assertThat(Colors.hex(0x80CC7832)).isEqualTo("#80CC7832");
        assertThat(Colors.parseHex("#cc7832")).hasValue(0xFFCC7832);
        assertThat(Colors.parseHex("80CC7832")).hasValue(0x80CC7832);
        assertThat(Colors.parseHex(" #F80 ")).hasValue(0xFFFF8800);
        assertThat(Colors.parseHex("#12345")).isEmpty();
        assertThat(Colors.parseHex("zz0000")).isEmpty();
    }

    @Test
    void overBlendsTranslucentColorsAndKeepsOpaqueOnes() {
        assertThat(Colors.over(0xFF0000FF, 0xFFFF0000, 255)).isEqualTo(0xFFFF0000);
        assertThat(Colors.over(0, 0x80FF0000, 255)).isEqualTo(0x80FF0000);
        int half = Colors.over(0xFF0000FF, 0xFFFF0000, 128);
        assertThat(Colors.alpha(half)).isEqualTo(255);
        assertThat(Colors.red(half)).isBetween(127, 129);
        assertThat(Colors.blue(half)).isBetween(126, 128);
        assertThat(Colors.over(0xFF123456, 0x00FFFFFF, 255)).isEqualTo(0xFF123456);
    }

    @Test
    void shadesGoFromDarkToLightAndShiftHue() {
        int green = 0xFF4CAF50;
        List<Integer> ramp = Colors.shades(green, 3);
        assertThat(ramp).hasSize(7);
        assertThat(ramp.get(3)).isEqualTo(green);
        for (int i = 1; i < ramp.size(); i++) {
            assertThat(Colors.luma(ramp.get(i))).isGreaterThan(Colors.luma(ramp.get(i - 1)));
        }
        double baseHue = Colors.toHsv(green).hue();
        assertThat(Colors.toHsv(ramp.getFirst()).hue()).isGreaterThan(baseHue);
        assertThat(Colors.toHsv(ramp.getLast()).hue()).isLessThan(baseHue);
        assertThat(ramp).allMatch(color -> Colors.alpha(color) == 255);
    }

    @Test
    void graysStayGray() {
        List<Integer> ramp = Colors.shades(0xFF808080, 2);
        assertThat(ramp).allMatch(color -> Colors.toHsv(color).saturation() < 0.01);
    }
}
