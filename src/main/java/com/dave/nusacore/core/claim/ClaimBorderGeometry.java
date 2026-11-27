package com.dave.nusacore.core.claim;

import java.util.ArrayList;
import java.util.List;

/**
 * Where to put particles so a claimed chunk's outline is visible.
 *
 * <p>Pure arithmetic with no game types, so it can be tested without a server. A chunk is 16 blocks wide; its edge
 * runs from {@code chunk * 16} to {@code chunk * 16 + 16}, so the outline sits on block corners and neighbouring
 * claims share the line between them.
 */
public final class ClaimBorderGeometry {
    /** Blocks along one side of a chunk. */
    public static final int CHUNK_SIZE = 16;

    /** One particle position. */
    public record Point(double x, double y, double z) { }

    private ClaimBorderGeometry() {
    }

    /**
     * The outline of one chunk at height {@code y}.
     *
     * @param step blocks between particles; it must divide 16 so the four corners are always included
     * @return {@code 64 / step} distinct points, corners included, each exactly once
     * @throws IllegalArgumentException if {@code step} is not 1, 2, 4, 8, or 16
     */
    public static List<Point> perimeter(int chunkX, int chunkZ, double y, int step) {
        if (step < 1 || step > CHUNK_SIZE || CHUNK_SIZE % step != 0) {
            throw new IllegalArgumentException("step must divide " + CHUNK_SIZE + ": " + step);
        }
        double minX = (double) chunkX * CHUNK_SIZE;
        double minZ = (double) chunkZ * CHUNK_SIZE;
        double maxX = minX + CHUNK_SIZE;
        double maxZ = minZ + CHUNK_SIZE;

        List<Point> points = new ArrayList<>(4 * (CHUNK_SIZE / step));
        for (int i = 0; i <= CHUNK_SIZE; i += step) {
            points.add(new Point(minX + i, y, minZ));
            points.add(new Point(minX + i, y, maxZ));
        }
        for (int i = step; i < CHUNK_SIZE; i += step) {
            points.add(new Point(minX, y, minZ + i));
            points.add(new Point(maxX, y, minZ + i));
        }
        return points;
    }

    /**
     * The outline of one claim rectangle at height {@code y}.
     *
     * <p>The edges sit on block boundaries, so two claims that share a border draw the same line rather than one
     * inside the other. A side shorter than {@code step} still gets both of its corners, which is what keeps a small
     * plot visible instead of vanishing between samples.
     */
    public static List<Point> perimeter(ClaimKey key, double y, int step) {
        if (step < 1) {
            throw new IllegalArgumentException("step must be at least 1: " + step);
        }
        double minX = key.minX();
        double minZ = key.minZ();
        double maxX = key.maxX() + 1.0;
        double maxZ = key.maxZ() + 1.0;
        List<Point> points = new ArrayList<>();
        for (double x = minX; x < maxX; x += step) {
            points.add(new Point(x, y, minZ));
            points.add(new Point(x, y, maxZ));
        }
        points.add(new Point(maxX, y, minZ));
        points.add(new Point(maxX, y, maxZ));
        for (double z = minZ + step; z < maxZ; z += step) {
            points.add(new Point(minX, y, z));
            points.add(new Point(maxX, y, z));
        }
        return points;
    }
}
