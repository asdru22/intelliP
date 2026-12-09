package com.asdrucorp.intellip.pixelart;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class SpriteSheetAndPaletteLibraryTest {

    @TempDir
    Path root;

    @Test
    void cellsSnapToTheGridAndStayInsideTheImage() {
        SpriteSheet sheet = SpriteSheet.EMPTY.withGrid(8);
        assertThat(sheet.cells(9, 9, 3, 2, 20, 20)).hasValueSatisfying(r -> assertThat(r).containsExactly(0, 0, 16,
                16));
        assertThat(sheet.cells(17, 17, 30, 30, 20, 20)).hasValueSatisfying(r -> assertThat(r).containsExactly(16, 16,
                4, 4));
        assertThat(sheet.cells(-20, -20, -10, -10, 20, 20)).isEmpty();
        assertThat(sheet.snap(5)).isEqualTo(8);
        assertThat(sheet.snap(-3)).isZero();
    }

    @Test
    void destinationStaysInsideTheFolderAndAddsPng() {
        SpriteSheet sheet = SpriteSheet.EMPTY.withFolder("out");
        assertThat(sheet.destination(root, new Slice(0, 0, 1, 1, "item/sword")))
                .contains(root.resolve("out/item/sword.png"));
        assertThat(sheet.destination(root, new Slice(0, 0, 1, 1, "gem.PNG"))).contains(root.resolve("out/gem.PNG"));
        assertThat(sheet.destination(root, new Slice(0, 0, 1, 1, "../x"))).isEmpty();
        assertThat(sheet.destination(root, new Slice(0, 0, 1, 1, ""))).isEmpty();
        assertThat(SpriteSheet.EMPTY.destination(root, new Slice(0, 0, 1, 1, "x"))).isEmpty();
    }

    @Test
    void canvasGrowingOnTheLeftMovesSlices() {
        Sprite sprite = Sprite.blank(4, 4).withSheet(SpriteSheet.EMPTY.withSlice(new Slice(0, 0, 2, 2, "a")));
        assertThat(sprite.resized(6, 4, 2, 0).sheet().slices().getFirst().x()).isEqualTo(2);
        assertThat(sprite.withNewLayer().sheet()).isEqualTo(sprite.sheet());
    }

    @Test
    void libraryReadsHexGimpAndPaintNetPalettes() throws IOException {
        PaletteLibrary library = new PaletteLibrary(root.resolve("fallback"));
        Path folder = library.folder(root);
        Files.createDirectories(folder);
        Files.writeString(folder.resolve("Oak.gpl"), """
                GIMP Palette
                Name: Oak
                Columns: 4
                # comment
                255   0   0	Red
                  0   0 255	Blue
                """);
        Files.writeString(folder.resolve("brass.txt"), """
                ; Paint.NET
                FFFFFFFF
                80000000
                """);
        library.save(root, "copper", List.of(0xFF102030, 0x80FFFFFF));

        assertThat(library.names(root)).containsExactly("brass", "copper", "Oak");
        assertThat(library.load(root, "Oak")).contains(List.of(0xFFFF0000, 0xFF0000FF));
        assertThat(library.load(root, "brass")).contains(List.of(0xFFFFFFFF, 0x80000000));
        assertThat(library.load(root, "copper")).contains(List.of(0xFF102030, 0x80FFFFFF));
        assertThat(Files.readString(folder.resolve("copper.hex"))).isEqualTo("102030\n80ffffff\n");
        assertThat(library.names(null)).isEmpty();
    }

    @Test
    void paletteNamesFollowWindowsRules() {
        assertThat(PaletteLibrary.validate("brass")).isNull();
        assertThat(PaletteLibrary.validate(" ")).isNotNull();
        assertThat(PaletteLibrary.validate("a:b")).contains("':'");
        assertThat(PaletteLibrary.validate("a.")).isNotNull();
    }
}
