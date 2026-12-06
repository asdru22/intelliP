package com.asdrucorp.intellip.structure;

import java.util.Locale;

/** The six faces of a block, named as block models and block states name them. */
public enum Direction {
    DOWN(0, -1, 0), UP(0, 1, 0), NORTH(0, 0, -1), SOUTH(0, 0, 1), WEST(-1, 0, 0), EAST(1, 0, 0);

    public final int dx;
    public final int dy;
    public final int dz;

    Direction(int dx, int dy, int dz) {
        this.dx = dx;
        this.dy = dy;
        this.dz = dz;
    }

    /** The direction {@code name} names ({@code "north"}, also {@code "bottom"} for down as old models write), or null. */
    public static Direction of(String name) {
        if (name == null) {
            return null;
        }
        return switch (name.toLowerCase(Locale.ROOT)) {
            case "down", "bottom" -> DOWN;
            case "up" -> UP;
            case "north" -> NORTH;
            case "south" -> SOUTH;
            case "west" -> WEST;
            case "east" -> EAST;
            default -> null;
        };
    }

    /** The direction nearest to the vector, or null for a zero vector. */
    public static Direction nearest(double x, double y, double z) {
        Direction best = null;
        double bestDot = 1e-6;
        for (Direction direction : values()) {
            double dot = x * direction.dx + y * direction.dy + z * direction.dz;
            if (dot > bestDot) {
                bestDot = dot;
                best = direction;
            }
        }
        return best;
    }
}
