package com.asdrucorp.intellip.presenter;

import com.asdrucorp.intellip.app.ImageIoPngCodec;
import com.asdrucorp.intellip.pixelart.PixelArtFiles;
import com.asdrucorp.intellip.pixelart.Pixels;
import com.asdrucorp.intellip.pixelart.Selection;
import com.asdrucorp.intellip.presenter.PixelEditorView.Button;
import com.asdrucorp.intellip.presenter.PixelEditorView.ColorState;
import com.asdrucorp.intellip.presenter.PixelEditorView.LayerRow;
import com.asdrucorp.intellip.presenter.PixelEditorView.Modifiers;
import com.asdrucorp.intellip.presenter.PixelEditorView.Option;
import com.asdrucorp.intellip.presenter.PixelEditorView.SheetState;
import com.asdrucorp.intellip.presenter.PixelEditorView.SliceRow;
import com.asdrucorp.intellip.presenter.PixelEditorView.Tool;
import com.asdrucorp.intellip.presenter.PixelEditorView.ToolState;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class PixelEditorPresenterTest {

    static final int RED = 0xFFFF0000;
    static final int BLUE = 0xFF0000FF;
    static final int WHITE = 0xFFFFFFFF;

    /** Hand-written fake pixel editor: records what the presenter pushes. */
    static final class FakePixelView implements PixelEditorView {
        Listener listener;
        Pixels image;
        Selection selection;
        List<LayerRow> layers = List.of();
        int activeLayer;
        List<Integer> palette = List.of();
        Set<Integer> used = Set.of();
        ColorState colors;
        ToolState tool;
        boolean canUndo;
        Pixels clipboard;
        String title;
        SheetState sheet;
        int[] sidebars;
        List<String> paletteMenu;
        final List<String> confirmations = new ArrayList<>();
        boolean confirmAnswer = true;
        String answer;

        @Override
        public void setListener(Listener listener) {
            this.listener = listener;
        }

        @Override
        public void showImage(Pixels image) {
            this.image = image;
        }

        @Override
        public void showSelection(Selection selection) {
            this.selection = selection;
        }

        @Override
        public void showLayers(List<LayerRow> layers, int active) {
            this.layers = layers;
            this.activeLayer = active;
        }

        @Override
        public void showPalette(List<Integer> colors, Set<Integer> used) {
            this.palette = colors;
            this.used = used;
        }

        @Override
        public void showColors(ColorState colors) {
            this.colors = colors;
        }

        @Override
        public void showTool(ToolState tool) {
            this.tool = tool;
        }

        @Override
        public void showUndoRedo(boolean canUndo, boolean canRedo) {
            this.canUndo = canUndo;
        }

        @Override
        public void copyToClipboard(Pixels image) {
            this.clipboard = image;
        }

        @Override
        public void showSheet(SheetState sheet) {
            this.sheet = sheet;
        }

        @Override
        public void setSidebarWidths(int paletteWidth, int sideWidth) {
            this.sidebars = new int[]{paletteWidth, sideWidth};
        }

        @Override
        public void showPaletteMenu(List<String> names) {
            this.paletteMenu = names;
        }

        @Override
        public boolean confirm(String title, String message, String confirmLabel) {
            confirmations.add(message);
            return confirmAnswer;
        }

        @Override
        public Optional<String> ask(String title, String message, String initial) {
            return Optional.ofNullable(answer);
        }

        @Override
        public void applyTheme(Theme theme) {
        }

        void click(int x, int y) {
            listener.onPress(x, y, Button.PRIMARY, Modifiers.NONE);
            listener.onRelease(x, y);
        }

        void drag(int x0, int y0, int x1, int y1) {
            listener.onPress(x0, y0, Button.PRIMARY, Modifiers.NONE);
            listener.onDrag(x1, y1);
            listener.onRelease(x1, y1);
        }
    }

    @TempDir
    Path root;

    private final ImageIoPngCodec codec = new ImageIoPngCodec();
    private final FakePixelView view = new FakePixelView();
    private final List<String> messages = new ArrayList<>();
    private PixelArtFiles files;
    private PixelEditorPresenter presenter;
    private Path png;

    @BeforeEach
    void setUp() throws IOException {
        files = new PixelArtFiles(codec, root.resolve("fallback"));
        presenter = new PixelEditorPresenter(view, files, new PixelEditorPresenter.Host() {
            @Override
            public Optional<Path> root() {
                return Optional.of(root);
            }

            @Override
            public void showMessage(String message) {
                messages.add(message);
            }
        });
        Pixels white = new Pixels(4, 4);
        white.fill(WHITE);
        png = root.resolve("item.png");
        Files.write(png, codec.encode(white));
        presenter.open(png);
        view.listener.onColorEdited(RED, true);
    }

    @Test
    void openShowsImageLayersAndPaletteOfItsColors() {
        assertThat(view.image.get(0, 0)).isEqualTo(WHITE);
        assertThat(view.layers).extracting(LayerRow::name).containsExactly("Layer 1");
        assertThat(view.palette).containsExactly(WHITE);
        assertThat(view.used).containsExactly(WHITE);
        assertThat(view.tool.tool()).isEqualTo(Tool.PENCIL);
        assertThat(presenter.modified()).isFalse();
    }

    @Test
    void readOnlyImagesRefuseEveryEditButStillPickAndSelect() {
        presenter.setReadOnly(true);
        messages.clear();

        view.drag(0, 0, 3, 0);
        view.listener.onToolSelected(Tool.FILL);
        view.click(1, 1);
        view.listener.onSwatchAdded();
        view.listener.onLayerAdded();
        view.listener.onLayerOpacityChanged(0, 10, false);
        view.listener.onFlip(true);
        view.listener.onPaste(new Pixels(1, 1));

        assertThat(view.image.get(0, 0)).isEqualTo(WHITE);
        assertThat(view.image.get(1, 1)).isEqualTo(WHITE);
        assertThat(view.palette).containsExactly(WHITE);
        assertThat(view.layers).hasSize(1);
        assertThat(presenter.modified()).isFalse();
        assertThat(view.canUndo).isFalse();
        assertThat(messages).isNotEmpty().allMatch(message -> message.contains("read-only"));

        view.listener.onToolSelected(Tool.EYEDROPPER);
        view.click(2, 2);
        assertThat(view.colors.primary()).isEqualTo(WHITE);
        view.listener.onSelectAll();
        assertThat(presenter.selection().isEmpty()).isFalse();
    }

    @Test
    void pencilStrokeDrawsALineAndUndoRedoesIt() {
        view.drag(0, 0, 3, 0);
        assertThat(view.image.get(0, 0)).isEqualTo(RED);
        assertThat(view.image.get(3, 0)).isEqualTo(RED);
        assertThat(view.image.get(0, 1)).isEqualTo(WHITE);
        assertThat(presenter.modified()).isTrue();
        assertThat(view.canUndo).isTrue();

        view.listener.onUndo();
        assertThat(view.image.get(0, 0)).isEqualTo(WHITE);
        assertThat(presenter.modified()).isFalse();
        view.listener.onRedo();
        assertThat(view.image.get(3, 0)).isEqualTo(RED);
    }

    @Test
    void shiftClickDrawsLineFromLastPoint() {
        view.click(0, 0);
        view.listener.onPress(3, 3, Button.PRIMARY, new Modifiers(true, false, false));
        view.listener.onRelease(3, 3);
        assertThat(view.image.get(1, 1)).isEqualTo(RED);
        assertThat(view.image.get(2, 2)).isEqualTo(RED);
        assertThat(view.image.get(1, 0)).isEqualTo(WHITE);
    }

    @Test
    void eraserClearsAndRightButtonPaintsSecondaryColor() {
        view.listener.onToolSelected(Tool.ERASER);
        view.click(1, 1);
        assertThat(view.image.get(1, 1)).isZero();

        view.listener.onToolSelected(Tool.PENCIL);
        view.listener.onColorTargetSelected(Button.SECONDARY);
        view.listener.onColorEdited(BLUE, true);
        view.listener.onPress(2, 2, Button.SECONDARY, Modifiers.NONE);
        view.listener.onRelease(2, 2);
        assertThat(view.image.get(2, 2)).isEqualTo(BLUE);
    }

    @Test
    void eyedropperAndAltPickColors() {
        view.click(0, 0);
        view.listener.onColorEdited(BLUE, true);
        view.listener.onPress(0, 0, Button.PRIMARY, new Modifiers(false, false, true));
        view.listener.onRelease(0, 0);
        assertThat(view.colors.primary()).isEqualTo(RED);
        assertThat(view.image.get(0, 0)).isEqualTo(RED);

        view.listener.onToolSelected(Tool.EYEDROPPER);
        view.listener.onPress(3, 3, Button.SECONDARY, Modifiers.NONE);
        view.listener.onRelease(3, 3);
        assertThat(view.colors.secondary()).isEqualTo(WHITE);
    }

    @Test
    void fillStaysInsideSelection() {
        view.listener.onToolSelected(Tool.SELECT);
        view.drag(0, 0, 1, 1);
        assertThat(view.selection.bounds()).hasValue(new Selection.Bounds(0, 0, 2, 2));
        view.listener.onToolSelected(Tool.FILL);
        view.click(0, 0);
        assertThat(view.image.get(1, 1)).isEqualTo(RED);
        assertThat(view.image.get(2, 2)).isEqualTo(WHITE);
    }

    @Test
    void clickWithSelectToolDeselects() {
        view.listener.onToolSelected(Tool.SELECT);
        view.drag(0, 0, 1, 1);
        view.click(3, 3);
        assertThat(view.selection.isEmpty()).isTrue();
    }

    @Test
    void moveToolMovesSelectedPixelsAndUndoPutsThemBack() {
        view.click(0, 0);
        view.listener.onToolSelected(Tool.SELECT);
        view.drag(0, 0, 1, 0);
        view.listener.onToolSelected(Tool.MOVE);
        view.drag(0, 0, 2, 2);
        assertThat(view.image.get(2, 2)).isEqualTo(RED);
        assertThat(view.image.get(3, 2)).isEqualTo(WHITE);
        assertThat(view.image.get(0, 0)).isZero();
        assertThat(view.image.get(1, 0)).isZero();
        assertThat(view.selection.bounds()).hasValue(new Selection.Bounds(2, 2, 2, 1));

        view.drag(2, 2, 3, 2);
        assertThat(view.image.get(3, 2)).isEqualTo(RED);
        assertThat(view.image.get(2, 2)).isEqualTo(WHITE);

        view.listener.onUndo();
        assertThat(view.image.get(2, 2)).isEqualTo(RED);
        view.listener.onUndo();
        assertThat(view.image.get(0, 0)).isEqualTo(RED);
    }

    @Test
    void copyAndPasteFloatsPixelsThatCanBeMoved() {
        view.click(0, 0);
        view.listener.onToolSelected(Tool.SELECT);
        view.drag(0, 0, 1, 0);
        view.listener.onCopy();
        assertThat(view.clipboard.width()).isEqualTo(2);
        view.listener.onDeselect();
        view.listener.onPaste(view.clipboard);
        assertThat(view.tool.tool()).isEqualTo(Tool.MOVE);
        view.drag(0, 0, 2, 3);
        assertThat(view.image.get(2, 3)).isEqualTo(RED);
        assertThat(view.image.get(0, 0)).isEqualTo(RED);
    }

    @Test
    void hiddenLayerCannotBePaintedOn() {
        view.listener.onLayerVisibilityChanged(0, false);
        view.click(0, 0);
        assertThat(messages).anyMatch(message -> message.contains("hidden"));
        view.listener.onLayerVisibilityChanged(0, true);
        assertThat(view.image.get(0, 0)).isEqualTo(WHITE);
    }

    @Test
    void layersAreAddedRenamedMergedAndSavedAsComposite() throws IOException {
        view.listener.onLayerAdded();
        assertThat(view.layers).extracting(LayerRow::name).containsExactly("Layer 1", "Layer 2");
        assertThat(view.activeLayer).isEqualTo(1);
        view.click(1, 1);
        view.listener.onLayerRenamed(1, "  Shine ");
        assertThat(view.layers.get(1).name()).isEqualTo("Shine");
        view.listener.onLayerOpacityChanged(1, 0, false);
        assertThat(view.image.get(1, 1)).isEqualTo(WHITE);
        view.listener.onLayerOpacityChanged(1, 255, true);

        presenter.save(png);
        assertThat(presenter.modified()).isFalse();
        assertThat(codec.decode(Files.readAllBytes(png)).get(1, 1)).isEqualTo(RED);

        FakePixelView other = new FakePixelView();
        new PixelEditorPresenter(other, files, new PixelEditorPresenter.Host() {
            @Override
            public Optional<Path> root() {
                return Optional.of(root);
            }

            @Override
            public void showMessage(String message) {
            }
        }).open(png);
        assertThat(other.layers).extracting(LayerRow::name).containsExactly("Layer 1", "Shine");

        view.listener.onLayerMergedDown();
        assertThat(view.layers).hasSize(1);
        assertThat(view.image.get(1, 1)).isEqualTo(RED);
    }

    @Test
    void selectingALayerIsNoEdit() throws IOException {
        view.listener.onLayerAdded();
        presenter.save(png);
        view.listener.onLayerSelected(0);
        assertThat(view.activeLayer).isZero();
        assertThat(presenter.modified()).isFalse();
    }

    @Test
    void editingASwatchChangesPaletteLiveAndCommitsOnRelease() {
        view.listener.onSwatchAdded();
        assertThat(view.palette).containsExactly(WHITE, RED);
        view.listener.onSwatchEditRequested(1);
        assertThat(view.colors.editingSwatch()).isEqualTo(1);
        assertThat(view.colors.primary()).isEqualTo(RED);

        view.listener.onColorEdited(0xFF00FF00, false);
        assertThat(view.palette).containsExactly(WHITE, 0xFF00FF00);
        view.listener.onColorEdited(BLUE, true);
        assertThat(view.palette).containsExactly(WHITE, BLUE);
        assertThat(presenter.modified()).isTrue();

        view.listener.onUndo();
        assertThat(view.palette).containsExactly(WHITE, RED);
    }

    @Test
    void pickingAnotherSwatchStopsEditing() {
        view.listener.onSwatchAdded();
        view.listener.onSwatchEditRequested(1);
        view.listener.onSwatchPicked(0, Button.PRIMARY);
        assertThat(view.colors.editingSwatch()).isEqualTo(-1);
        assertThat(view.colors.primary()).isEqualTo(WHITE);
        view.listener.onColorEdited(BLUE, true);
        assertThat(view.palette).containsExactly(WHITE, RED);
    }

    @Test
    void paletteFromImageSortAndCopyFromAnotherPng() throws IOException {
        view.click(0, 0);
        view.listener.onPaletteFromImage();
        assertThat(view.palette).containsExactlyInAnyOrder(WHITE, RED);
        view.listener.onPaletteSorted();
        assertThat(view.palette).containsExactly(WHITE, RED);

        Pixels blue = new Pixels(2, 2);
        blue.fill(BLUE);
        Path other = root.resolve("other.png");
        Files.write(other, codec.encode(blue));
        view.listener.onPaletteCopied(other);
        assertThat(view.palette).containsExactly(BLUE);
    }

    @Test
    void mirrorAndPixelPerfectOptionsApplyToStrokes() {
        view.listener.onOptionChanged(Option.MIRROR_X, true);
        view.click(0, 0);
        assertThat(view.image.get(3, 0)).isEqualTo(RED);
        view.listener.onOptionChanged(Option.MIRROR_X, false);
        view.listener.onOptionChanged(Option.PIXEL_PERFECT, true);
        view.listener.onPress(0, 1, Button.PRIMARY, Modifiers.NONE);
        view.listener.onDrag(1, 1);
        view.listener.onDrag(1, 2);
        view.listener.onRelease(1, 2);
        assertThat(view.image.get(1, 1)).isEqualTo(WHITE);
        assertThat(view.tool.options()).contains(Option.PIXEL_PERFECT, Option.CONTIGUOUS);
    }

    @Test
    void flipAndCanvasSize() {
        view.click(0, 0);
        view.listener.onFlip(true);
        assertThat(view.image.get(3, 0)).isEqualTo(RED);
        view.listener.onCanvasSize(8, 6, 0.5, 0.5);
        assertThat(view.image.width()).isEqualTo(8);
        assertThat(view.image.get(5, 1)).isEqualTo(RED);
        assertThat(view.image.get(0, 0)).isZero();
    }

    @Test
    void emptyFileCountsAsModifiedSoItGetsWritten() throws IOException {
        Path empty = root.resolve("new.png");
        Files.createFile(empty);
        presenter.open(empty);
        assertThat(view.image.width()).isEqualTo(PixelArtFiles.NEW_SIZE);
        assertThat(presenter.modified()).isTrue();
        presenter.save(empty);
        assertThat(codec.decode(Files.readAllBytes(empty)).width()).isEqualTo(PixelArtFiles.NEW_SIZE);
    }

    @Test
    void reloadsWhenFileChangedOnDiskAndNotModified() throws IOException {
        Pixels blue = new Pixels(4, 4);
        blue.fill(BLUE);
        Files.write(png, codec.encode(blue));
        Files.setLastModifiedTime(png, java.nio.file.attribute.FileTime.fromMillis(System.currentTimeMillis() + 5000));
        assertThat(presenter.reloadIfChanged(png)).isTrue();
        assertThat(view.image.get(0, 0)).isEqualTo(BLUE);

        view.click(0, 0);
        Files.setLastModifiedTime(png, java.nio.file.attribute.FileTime.fromMillis(System.currentTimeMillis() + 9000));
        assertThat(presenter.reloadIfChanged(png)).isFalse();
    }

    // ------------------------------------------------------------------------------------------ saved palettes

    @Test
    void paletteSavedWithProjectLoadsIntoAnotherImage() throws IOException {
        view.listener.onSwatchAdded();
        view.answer = "brass";
        view.listener.onPaletteSaveRequested();
        assertThat(root.resolve(".intellip/palettes/brass.hex")).exists();

        view.listener.onPaletteMenuRequested();
        assertThat(view.paletteMenu).containsExactly("brass");

        Pixels blue = new Pixels(2, 2);
        blue.fill(BLUE);
        Path other = root.resolve("other.png");
        Files.write(other, codec.encode(blue));
        presenter.open(other);
        assertThat(view.palette).containsExactly(BLUE);
        view.listener.onPaletteLoaded("brass");
        assertThat(view.palette).containsExactly(WHITE, RED);
        view.listener.onUndo();
        assertThat(view.palette).containsExactly(BLUE);

        view.answer = "brass";
        view.confirmAnswer = false;
        view.listener.onPaletteSaveRequested();
        assertThat(view.confirmations).hasSize(1);
        assertThat(files.palettes().load(root, "brass")).contains(List.of(WHITE, RED));

        view.confirmAnswer = true;
        view.listener.onPaletteDeleted("brass");
        assertThat(files.palettes().names(root)).isEmpty();
    }

    @Test
    void badPaletteNameIsRefused() {
        view.answer = "a/b";
        view.listener.onPaletteSaveRequested();
        assertThat(messages).last().asString().contains("'/'");
        assertThat(files.palettes().names(root)).isEmpty();
    }

    // ------------------------------------------------------------------------------------------- sprite sheets

    private Path openSheet() throws IOException {
        Pixels sheet = new Pixels(48, 16);
        sheet.set(1, 1, RED);
        sheet.set(20, 3, BLUE);
        Path file = root.resolve("art/items.png");
        Files.createDirectories(file.getParent());
        Files.write(file, codec.encode(sheet));
        presenter.open(file);
        view.listener.onToolSelected(Tool.SLICE);
        return file;
    }

    @Test
    void sliceToolDrawsSlicesSnappedToTheGrid() throws IOException {
        openSheet();
        assertThat(view.sheet.shown()).isTrue();
        view.drag(2, 2, 5, 5);
        assertThat(view.sheet.slices()).extracting(SliceRow::x, SliceRow::y, SliceRow::width, SliceRow::height,
                SliceRow::name).containsExactly(org.assertj.core.groups.Tuple.tuple(0, 0, 16, 16, "items_1"));
        assertThat(view.sheet.selected()).isZero();
        assertThat(presenter.modified()).isTrue();

        // Dragging a slice moves it by whole cells; a click picks it.
        view.drag(3, 3, 19, 4);
        assertThat(view.sheet.slices().getFirst().x()).isEqualTo(16);
        view.listener.onUndo();
        assertThat(view.sheet.slices().getFirst().x()).isZero();
        view.listener.onUndo();
        assertThat(view.sheet.slices()).isEmpty();
    }

    @Test
    void sliceToolLeavesFullyTransparentCellsAlone() throws IOException {
        openSheet();
        view.drag(33, 2, 40, 5);
        assertThat(view.sheet.slices()).isEmpty();
        assertThat(presenter.modified()).isFalse();
        assertThat(messages).last().asString().contains("transparent");

        // A slice over several cells is fine when one of them has pixels.
        view.drag(40, 2, 20, 5);
        assertThat(view.sheet.slices()).extracting(SliceRow::x, SliceRow::width).containsExactly(
                org.assertj.core.groups.Tuple.tuple(16, 32));
    }

    @Test
    void slicesFromGridSkipEmptyCellsAndCutOutIntoTheFolder() throws IOException {
        Path sheetFile = openSheet();
        view.listener.onSlicesFromGrid();
        assertThat(view.sheet.slices()).extracting(SliceRow::name).containsExactly("items_1", "items_2");
        assertThat(view.sheet.slices()).allMatch(SliceRow::problem);

        view.listener.onSlicesCutOut();
        assertThat(messages).last().asString().contains("folder");

        view.listener.onSliceFolderChanged(root.resolve("pack/assets/x/textures/item").toString());
        assertThat(view.sheet.folder()).isEqualTo("pack/assets/x/textures/item");
        view.listener.onSliceRenamed(1, "sapphire");
        assertThat(view.sheet.slices()).extracting(SliceRow::destination).containsExactly(
                "pack/assets/x/textures/item/items_1.png", "pack/assets/x/textures/item/sapphire.png");

        view.listener.onSlicesCutOut();
        Pixels ruby = codec.decode(Files.readAllBytes(root.resolve("pack/assets/x/textures/item/items_1.png")));
        Pixels sapphire = codec.decode(Files.readAllBytes(root.resolve("pack/assets/x/textures/item/sapphire.png")));
        assertThat(ruby.width()).isEqualTo(16);
        assertThat(ruby.get(1, 1)).isEqualTo(RED);
        assertThat(sapphire.get(4, 3)).isEqualTo(BLUE);
        assertThat(view.confirmations).isEmpty();

        // Again: the files exist, so it asks first.
        view.confirmAnswer = false;
        view.listener.onSlicesCutOut();
        assertThat(view.confirmations).hasSize(1);

        // The slices are kept with the sheet.
        presenter.save(sheetFile);
        presenter.open(sheetFile);
        assertThat(view.sheet.slices()).extracting(SliceRow::name).containsExactly("items_1", "sapphire");
        assertThat(view.sheet.folder()).isEqualTo("pack/assets/x/textures/item");
    }

    @Test
    void sliceProblemsAreShownAndBlockCuttingOut() throws IOException {
        openSheet();
        view.listener.onSlicesFromGrid();
        view.listener.onSliceFolderChanged("out");
        view.listener.onSliceRenamed(1, "items_1");
        assertThat(view.sheet.slices()).extracting(SliceRow::destination).containsOnly(
                "another slice has the same name");
        view.listener.onSliceRenamed(1, "../escape");
        assertThat(view.sheet.slices().get(1).destination()).isEqualTo("the name leaves the destination folder");
        view.listener.onSlicesCutOut();
        assertThat(root.resolve("out")).doesNotExist();
        view.listener.onSliceSelected(1);
        view.listener.onDeleteSelection();
        assertThat(view.sheet.slices()).hasSize(1);
    }

    @Test
    void slicesShowOnlyWithTheSliceTool() throws IOException {
        openSheet();
        view.listener.onSlicesFromGrid();
        assertThat(view.sheet.shown()).isTrue();
        view.listener.onToolSelected(Tool.PENCIL);
        assertThat(view.sheet.shown()).isFalse();
        assertThat(view.sheet.slices()).hasSize(2);
    }

    @Test
    void sidebarDragsGoToTheHostAndWidthsToTheView() {
        List<int[]> resized = new ArrayList<>();
        PixelEditorPresenter other = new PixelEditorPresenter(view, files, new PixelEditorPresenter.Host() {
            @Override
            public Optional<Path> root() {
                return Optional.of(root);
            }

            @Override
            public void showMessage(String message) {
            }

            @Override
            public void sidebarsResized(int paletteWidth, int sideWidth) {
                resized.add(new int[]{paletteWidth, sideWidth});
            }
        });
        view.listener.onSidebarsResized(90, 350);
        assertThat(resized).singleElement().satisfies(widths -> assertThat(widths).containsExactly(90, 350));
        other.setSidebarWidths(0, 280);
        assertThat(view.sidebars).containsExactly(0, 280);
    }
}
