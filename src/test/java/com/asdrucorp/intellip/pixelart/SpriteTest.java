package com.asdrucorp.intellip.pixelart;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class SpriteTest {

    private static final int RED = 0xFFFF0000;
    private static final int BLUE = 0xFF0000FF;

    private static Pixels filled(int color) {
        Pixels pixels = new Pixels(2, 2);
        pixels.fill(color);
        return pixels;
    }

    @Test
    void compositeDrawsVisibleLayersBottomFirstAtTheirOpacity() {
        Sprite sprite = new Sprite(2, 2, List.of(Layer.of("bottom", filled(BLUE)), Layer.of("top", filled(RED))), 1,
                List.of());
        assertThat(sprite.composite().get(0, 0)).isEqualTo(RED);
        assertThat(sprite.withLayer(1, sprite.layers().get(1).withVisible(false)).composite().get(0, 0)).isEqualTo(BLUE);
        int half = sprite.withLayer(1, sprite.layers().get(1).withOpacity(128)).composite().get(0, 0);
        assertThat(Colors.red(half)).isBetween(127, 129);
    }

    @Test
    void ofTakesPaletteFromImageAndBlankGetsGrays() {
        assertThat(Sprite.of(filled(RED)).palette()).containsExactly(RED);
        assertThat(Sprite.of(new Pixels(2, 2)).palette()).isEqualTo(Palette.grayRamp());
        assertThat(Sprite.blank(16, 16).layers()).hasSize(1);
    }

    @Test
    void layersAreAddedAboveActiveWithFreeNames() {
        Sprite sprite = Sprite.blank(2, 2).withNewLayer().withNewLayer();
        assertThat(sprite.layers()).extracting(Layer::name).containsExactly("Layer 1", "Layer 2", "Layer 3");
        assertThat(sprite.active()).isEqualTo(2);
        Sprite duplicated = sprite.withActive(0).withDuplicatedLayer();
        assertThat(duplicated.layers()).extracting(Layer::name)
                .containsExactly("Layer 1", "Layer 1 copy", "Layer 2", "Layer 3");
        assertThat(duplicated.active()).isEqualTo(1);
    }

    @Test
    void lastLayerCannotBeDeleted() {
        Sprite sprite = Sprite.blank(2, 2);
        assertThat(sprite.withoutActiveLayer()).isSameAs(sprite);
        Sprite two = sprite.withNewLayer().withoutActiveLayer();
        assertThat(two.layers()).hasSize(1);
        assertThat(two.active()).isZero();
    }

    @Test
    void movingKeepsTheActiveLayer() {
        Sprite sprite = Sprite.blank(2, 2).withNewLayer().withNewLayer().withActive(1);
        Sprite moved = sprite.withLayerMoved(2, 0);
        assertThat(moved.layers()).extracting(Layer::name).containsExactly("Layer 3", "Layer 1", "Layer 2");
        assertThat(moved.activeLayer().name()).isEqualTo("Layer 2");
        Sprite movedActive = sprite.withLayerMoved(1, 2);
        assertThat(movedActive.activeLayer().name()).isEqualTo("Layer 2");
        assertThat(movedActive.active()).isEqualTo(2);
    }

    @Test
    void mergeDownDrawsActiveIntoLayerBelow() {
        Pixels top = new Pixels(2, 2);
        top.set(0, 0, RED);
        Sprite sprite = new Sprite(2, 2, List.of(Layer.of("bottom", filled(BLUE)), Layer.of("top", top)), 1, List.of());
        Sprite merged = sprite.withActiveMergedDown();
        assertThat(merged.layers()).hasSize(1);
        assertThat(merged.activeLayer().name()).isEqualTo("bottom");
        assertThat(merged.activeLayer().pixels().get(0, 0)).isEqualTo(RED);
        assertThat(merged.activeLayer().pixels().get(1, 1)).isEqualTo(BLUE);
        assertThat(sprite.withActive(0).withActiveMergedDown().layers()).hasSize(2);
    }

    @Test
    void resizedPlacesEveryLayer() {
        Sprite resized = Sprite.of(filled(RED)).resized(4, 3, 1, 1);
        assertThat(resized.width()).isEqualTo(4);
        assertThat(resized.composite().get(0, 0)).isZero();
        assertThat(resized.composite().get(1, 1)).isEqualTo(RED);
        assertThat(resized.composite().get(2, 2)).isEqualTo(RED);
        assertThat(resized.composite().get(3, 2)).isZero();
    }

    @Test
    void historyUndoesRedoesAndDropsRedoOnNewEdit() {
        Sprite a = Sprite.blank(2, 2);
        Sprite b = a.withNewLayer();
        Sprite c = b.withNewLayer();
        History history = new History(a);
        history.push(b);
        history.push(c);
        assertThat(history.undo()).isSameAs(b);
        assertThat(history.undo()).isSameAs(a);
        assertThat(history.canUndo()).isFalse();
        assertThat(history.redo()).isSameAs(b);
        history.push(a.withActive(0).withNewLayer());
        assertThat(history.canRedo()).isFalse();
    }

    @Test
    void historyDropsOldestStatesPastItsBudget() {
        Sprite state = Sprite.blank(4, 4);
        History history = new History(state, 4 * 16);
        for (int i = 0; i < 10; i++) {
            state = state.withActivePixels(new Pixels(4, 4));
            history.push(state);
        }
        int undos = 0;
        while (history.canUndo()) {
            history.undo();
            undos++;
        }
        assertThat(undos).isBetween(1, 3);
    }
}
