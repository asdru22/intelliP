package com.asdrucorp.intellip.pixelart;

import com.asdrucorp.intellip.app.ImageIoPngCodec;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.awt.image.IndexColorModel;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class PixelArtFilesTest {

    private static final int RED = 0xFFFF0000;
    private static final int BLUE = 0xFF0000FF;

    @TempDir
    Path root;
    @TempDir
    Path fallback;

    private final ImageIoPngCodec codec = new ImageIoPngCodec();

    private PixelArtFiles files() {
        return new PixelArtFiles(codec, fallback);
    }

    private Path png(String relative, Pixels pixels) throws IOException {
        Path file = root.resolve(relative);
        Files.createDirectories(file.getParent());
        Files.write(file, codec.encode(pixels));
        return file;
    }

    private static Pixels filled(int width, int height, int color) {
        Pixels pixels = new Pixels(width, height);
        pixels.fill(color);
        return pixels;
    }

    @Test
    void codecReadsIndexedPngsAsArgb() throws IOException {
        byte[] r = {(byte) 255, 0};
        byte[] g = {0, 0};
        byte[] b = {0, (byte) 255};
        byte[] a = {(byte) 255, 0};
        BufferedImage indexed = new BufferedImage(2, 1, BufferedImage.TYPE_BYTE_INDEXED,
                new IndexColorModel(1, 2, r, g, b, a));
        indexed.getRaster().setSample(0, 0, 0, 0);
        indexed.getRaster().setSample(1, 0, 0, 1);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(indexed, "png", out);
        Pixels pixels = codec.decode(out.toByteArray());
        assertThat(pixels.argb()).containsExactly(RED, 0);
        assertThat(codec.decode(codec.encode(pixels))).isEqualTo(pixels);
    }

    @Test
    void firstOpenHasOneLayerAndThePaletteOfTheImage() throws IOException {
        Path file = png("pack/assets/ns/textures/item/ruby.png", filled(4, 4, RED));
        PixelArtFiles.Loaded loaded = files().load(root, file);
        assertThat(loaded.layersRestored()).isFalse();
        assertThat(loaded.sprite().layers()).hasSize(1);
        assertThat(loaded.sprite().palette()).containsExactly(RED);
    }

    @Test
    void emptyFileOpensBlank() throws IOException {
        Path file = root.resolve("new.png");
        Files.createFile(file);
        Sprite sprite = files().load(root, file).sprite();
        assertThat(sprite.width()).isEqualTo(PixelArtFiles.NEW_SIZE);
        assertThat(sprite.palette()).isEqualTo(Palette.grayRamp());
    }

    @Test
    void savingWritesTheCompositeAndRestoresLayersAndPalette() throws IOException {
        Path file = png("pack/assets/ns/textures/item/ruby.png", filled(2, 2, BLUE));
        PixelArtFiles files = files();
        Pixels top = new Pixels(2, 2);
        top.set(0, 0, RED);
        Sprite sprite = files.load(root, file).sprite().withNewLayer().withActivePixels(top)
                .withPalette(List.of(0xFF123456, RED));
        files.save(root, file, sprite);

        assertThat(codec.decode(Files.readAllBytes(file))).isEqualTo(sprite.composite());
        assertThat(root.resolve(".intellip/pixelart/pack/assets/ns/textures/item/ruby.png.json")).isRegularFile();
        PixelArtFiles.Loaded reopened = files.load(root, file);
        assertThat(reopened.layersRestored()).isTrue();
        assertThat(reopened.sprite().layers()).extracting(Layer::name).containsExactly("Layer 1", "Layer 2");
        assertThat(reopened.sprite().active()).isEqualTo(1);
        assertThat(reopened.sprite().palette()).containsExactly(0xFF123456, RED);
    }

    @Test
    void pngChangedElsewhereDropsLayersButKeepsPalette() throws IOException {
        Path file = png("tex.png", filled(2, 2, BLUE));
        PixelArtFiles files = files();
        files.save(root, file, files.load(root, file).sprite().withNewLayer().withPalette(List.of(0xFF123456)));
        Files.write(file, codec.encode(filled(2, 2, RED)));

        PixelArtFiles.Loaded reopened = files.load(root, file);
        assertThat(reopened.layersRestored()).isFalse();
        assertThat(reopened.sprite().layers()).hasSize(1);
        assertThat(reopened.sprite().composite().get(0, 0)).isEqualTo(RED);
        assertThat(reopened.sprite().palette()).containsExactly(0xFF123456);
    }

    @Test
    void sidecarsFollowRenamedFilesAndFolders() throws IOException {
        Path file = png("pack/textures/a.png", filled(2, 2, BLUE));
        PixelArtFiles files = files();
        files.save(root, file, files.load(root, file).sprite().withPalette(List.of(0xFF123456)));

        Path renamed = root.resolve("pack/textures/b.png");
        Files.move(file, renamed);
        files.moved(root, file, renamed);
        assertThat(files.load(root, renamed).sprite().palette()).containsExactly(0xFF123456);

        Path folder = root.resolve("pack/moved");
        Files.move(root.resolve("pack/textures"), folder);
        files.moved(root, root.resolve("pack/textures"), folder);
        assertThat(files.load(root, folder.resolve("b.png")).sprite().palette()).containsExactly(0xFF123456);
    }

    @Test
    void filesOutsideTheProjectUseTheFallbackFolder() throws IOException {
        Path file = png("outside.png", filled(2, 2, BLUE));
        PixelArtFiles files = files();
        files.save(null, file, files.load(null, file).sprite().withPalette(List.of(0xFF123456)));
        assertThat(files.sidecar(null, file)).startsWith(fallback);
        assertThat(files.load(null, file).sprite().palette()).containsExactly(0xFF123456);
        assertThat(files.palette(null, file)).hasValue(List.of(0xFF123456));
    }
}
