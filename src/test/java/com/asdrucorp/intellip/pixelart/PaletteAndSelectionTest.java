package com.asdrucorp.intellip.pixelart;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class PaletteAndSelectionTest {

    @Test
    void paletteNeverHoldsTheSameColorTwice() {
        List<Integer> palette = Palette.add(List.of(0xFF000000), 0xFF000000);
        assertThat(palette).containsExactly(0xFF000000);
        palette = Palette.add(palette, 0xFFFFFFFF);
        assertThat(Palette.set(palette, 1, 0xFF000000)).containsExactly(0xFF000000);
        assertThat(Palette.move(List.of(1, 2, 3), 0, 2)).containsExactly(2, 3, 1);
        assertThat(Palette.remove(List.of(1, 2, 3), 1)).containsExactly(1, 3);
    }

    @Test
    void sortedPutsGraysFirstThenHuesDarkToLight() {
        int darkRed = 0xFF800000;
        int red = 0xFFFF0000;
        int blue = 0xFF0000FF;
        int gray = 0xFF808080;
        int black = 0xFF000000;
        assertThat(Palette.sorted(List.of(blue, red, gray, darkRed, black)))
                .containsExactly(black, gray, darkRed, red, blue);
    }

    @Test
    void fromImageSkipsTransparentPixels() {
        Pixels pixels = new Pixels(3, 1, new int[]{0, 0xFFFF0000, 0xFFFF0000});
        assertThat(Palette.fromImage(pixels)).containsExactly(0xFFFF0000);
    }

    @Test
    void selectionRectangleBoundsAndCombinations() {
        Selection rect = Selection.rectangle(8, 8, 5, 6, 2, 3);
        assertThat(rect.bounds()).hasValue(new Selection.Bounds(2, 3, 4, 4));
        assertThat(rect.contains(2, 3)).isTrue();
        assertThat(rect.contains(6, 3)).isFalse();
        Selection minus = rect.minus(Selection.rectangle(8, 8, 2, 3, 3, 6));
        assertThat(minus.bounds()).hasValue(new Selection.Bounds(4, 3, 2, 4));
        assertThat(minus.union(rect)).isEqualTo(rect);
        assertThat(Selection.none(8, 8).allows(7, 7)).isTrue();
        assertThat(rect.allows(7, 7)).isFalse();
        assertThat(Selection.rectangle(4, 4, -3, -3, 9, 9)).isEqualTo(Selection.all(4, 4));
    }

    @Test
    void selectionCopiesClearsAndMoves() {
        Pixels pixels = new Pixels(3, 3);
        pixels.fill(0xFF00FF00);
        Selection corner = Selection.rectangle(3, 3, 1, 1, 2, 2);
        Pixels copy = corner.copyOf(pixels).orElseThrow();
        assertThat(copy.width()).isEqualTo(2);
        assertThat(copy.argb()).containsOnly(0xFF00FF00);
        corner.clear(pixels);
        assertThat(pixels.get(1, 1)).isZero();
        assertThat(pixels.get(0, 0)).isEqualTo(0xFF00FF00);
        assertThat(corner.offset(1, 1).bounds()).hasValue(new Selection.Bounds(2, 2, 1, 1));
        assertThat(Selection.opaque(3, 3, copy, -1, 0).bounds()).hasValue(new Selection.Bounds(0, 0, 1, 2));
    }
}
