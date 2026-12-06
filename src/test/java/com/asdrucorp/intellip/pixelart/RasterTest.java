package com.asdrucorp.intellip.pixelart;

import com.asdrucorp.intellip.pixelart.Raster.Point;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class RasterTest {

    private static final int RED = 0xFFFF0000;

    @Test
    void lineIncludesBothEndsAndHasNoGaps() {
        List<Point> line = Raster.line(0, 0, 5, 2);
        assertThat(line.getFirst()).isEqualTo(new Point(0, 0));
        assertThat(line.getLast()).isEqualTo(new Point(5, 2));
        assertThat(line).hasSize(6);
        for (int i = 1; i < line.size(); i++) {
            assertThat(Math.abs(line.get(i).x() - line.get(i - 1).x())).isLessThanOrEqualTo(1);
            assertThat(Math.abs(line.get(i).y() - line.get(i - 1).y())).isLessThanOrEqualTo(1);
        }
        assertThat(Raster.line(3, 3, 3, 3)).containsExactly(new Point(3, 3));
    }

    @Test
    void pixelPerfectDropsLCorners() {
        List<Point> path = List.of(new Point(0, 0), new Point(1, 0), new Point(1, 1), new Point(2, 1), new Point(2, 1));
        assertThat(Raster.cleanPath(path, false))
                .containsExactly(new Point(0, 0), new Point(1, 0), new Point(1, 1), new Point(2, 1));
        assertThat(Raster.cleanPath(path, true)).containsExactly(new Point(0, 0), new Point(1, 1), new Point(2, 1));
    }

    @Test
    void dabPaintsBrushSquareInsideImageAndSelection() {
        Pixels pixels = new Pixels(4, 4);
        Raster.dab(pixels, List.of(new Point(0, 0)), 3, RED, Raster.Paint.REPLACE, Raster.Mirror.NONE,
                Selection.none(4, 4));
        assertThat(pixels.get(0, 0)).isEqualTo(RED);
        assertThat(pixels.get(1, 1)).isEqualTo(RED);
        assertThat(pixels.get(2, 2)).isZero();

        Pixels clipped = new Pixels(4, 4);
        Raster.dab(clipped, List.of(new Point(1, 1)), 3, RED, Raster.Paint.REPLACE, Raster.Mirror.NONE,
                Selection.rectangle(4, 4, 1, 1, 3, 3));
        assertThat(clipped.get(0, 0)).isZero();
        assertThat(clipped.get(1, 1)).isEqualTo(RED);
        assertThat(clipped.get(2, 2)).isEqualTo(RED);
    }

    @Test
    void translucentStrokeDoesNotBuildUpWhereDabsOverlap() {
        Pixels pixels = new Pixels(3, 1);
        int translucent = 0x80FF0000;
        Raster.dab(pixels, List.of(new Point(0, 0), new Point(1, 0), new Point(0, 0)), 2, translucent,
                Raster.Paint.BLEND, Raster.Mirror.NONE, Selection.none(3, 1));
        assertThat(pixels.get(0, 0)).isEqualTo(translucent);
        assertThat(pixels.get(1, 0)).isEqualTo(translucent);
    }

    @Test
    void mirrorDrawsReflectedCopies() {
        Pixels pixels = new Pixels(4, 4);
        Raster.dab(pixels, List.of(new Point(0, 1)), 1, RED, Raster.Paint.REPLACE, new Raster.Mirror(true, true),
                Selection.none(4, 4));
        assertThat(pixels.get(0, 1)).isEqualTo(RED);
        assertThat(pixels.get(3, 1)).isEqualTo(RED);
        assertThat(pixels.get(0, 2)).isEqualTo(RED);
        assertThat(pixels.get(3, 2)).isEqualTo(RED);
    }

    @Test
    void regionIsContiguousOrGlobal() {
        Pixels pixels = new Pixels(5, 1, new int[]{RED, RED, 0, RED, RED});
        Selection contiguous = Raster.region(pixels, 0, 0, true, Selection.none(5, 1));
        assertThat(contiguous.contains(1, 0)).isTrue();
        assertThat(contiguous.contains(3, 0)).isFalse();
        Selection global = Raster.region(pixels, 0, 0, false, Selection.none(5, 1));
        assertThat(global.contains(3, 0)).isTrue();
        assertThat(global.contains(2, 0)).isFalse();
        assertThat(Raster.region(pixels, 9, 9, true, Selection.none(5, 1)).isEmpty()).isTrue();
    }

    @Test
    void fillReplacesArea() {
        Pixels pixels = new Pixels(3, 3);
        Raster.fill(pixels, Raster.region(pixels, 1, 1, true, Selection.none(3, 3)), RED);
        assertThat(pixels.argb()).containsOnly(RED);
    }

    @Test
    void flipMirrorsWholeImageOrSelection() {
        Pixels row = new Pixels(3, 1, new int[]{1 | 0xFF000000, 2 | 0xFF000000, 3 | 0xFF000000});
        Raster.flip(row, Selection.none(3, 1), true);
        assertThat(row.argb()).containsExactly(3 | 0xFF000000, 2 | 0xFF000000, 1 | 0xFF000000);

        Pixels part = new Pixels(4, 1, new int[]{0xFF000001, 0xFF000002, 0xFF000003, 0xFF000004});
        Raster.flip(part, Selection.rectangle(4, 1, 0, 0, 1, 0), true);
        assertThat(part.argb()).containsExactly(0xFF000002, 0xFF000001, 0xFF000003, 0xFF000004);
    }
}
