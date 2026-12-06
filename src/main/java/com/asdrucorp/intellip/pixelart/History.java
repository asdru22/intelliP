package com.asdrucorp.intellip.pixelart;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/**
 * Undo and redo over {@link Sprite} states. Sprites share unchanged layers, so each state costs about the pixels its
 * edit touched; the oldest states are dropped once the history holds more than {@code maxPixels} pixels of its own.
 */
public final class History {

    private final List<Sprite> states = new ArrayList<>();
    private final long maxPixels;
    private int position;

    public History(Sprite initial, long maxPixels) {
        this.maxPixels = maxPixels;
        states.add(initial);
    }

    public History(Sprite initial) {
        this(initial, 16L * 1024 * 1024);
    }

    public Sprite current() {
        return states.get(position);
    }

    /** Makes {@code next} the current state; the states that could be redone are dropped. */
    public void push(Sprite next) {
        if (next == current()) {
            return;
        }
        states.subList(position + 1, states.size()).clear();
        states.add(next);
        position = states.size() - 1;
        trim();
    }

    /** Replaces the current state without a new undo step (a preview of an edit in progress). */
    public void replaceCurrent(Sprite state) {
        states.set(position, state);
    }

    public boolean canUndo() {
        return position > 0;
    }

    public boolean canRedo() {
        return position < states.size() - 1;
    }

    public Sprite undo() {
        if (canUndo()) {
            position--;
        }
        return current();
    }

    public Sprite redo() {
        if (canRedo()) {
            position++;
        }
        return current();
    }

    private void trim() {
        while (states.size() > 2 && ownPixels() > maxPixels) {
            states.removeFirst();
            position--;
        }
    }

    /** The pixels held by the history, counting each shared layer image once. */
    private long ownPixels() {
        Map<Pixels, Boolean> seen = new IdentityHashMap<>();
        long total = 0;
        for (Sprite state : states) {
            for (Layer layer : state.layers()) {
                if (seen.put(layer.pixels(), Boolean.TRUE) == null) {
                    total += (long) layer.pixels().width() * layer.pixels().height();
                }
            }
        }
        return total;
    }
}
