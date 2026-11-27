package com.dave.nusacore.core.claim;

import net.minecraft.core.BlockPos;

import java.util.Objects;

/** Inclusive block rectangle owned by one claim in one dimension. */
public record ClaimArea(String dimension, BlockPos first, BlockPos second) {
    public static final int MAX_BLOCK_SPAN = 256;

    public ClaimArea {
        Objects.requireNonNull(dimension, "dimension");
        Objects.requireNonNull(first, "first");
        Objects.requireNonNull(second, "second");
        first = first.immutable();
        second = second.immutable();
        ClaimKey.at(dimension, first.getX(), first.getZ());
        if (span(first.getX(), second.getX()) > MAX_BLOCK_SPAN
                || span(first.getZ(), second.getZ()) > MAX_BLOCK_SPAN) {
            throw new IllegalArgumentException("claim area is too large");
        }
    }

    public static ClaimArea fromCorners(String dimension, BlockPos first, BlockPos second) {
        return new ClaimArea(dimension, first, second);
    }

    public ClaimKey key() {
        return new ClaimKey(dimension, minX(), minZ(), maxX(), maxZ());
    }

    public int minX() {
        return Math.min(first.getX(), second.getX());
    }

    public int maxX() {
        return Math.max(first.getX(), second.getX());
    }

    public int minZ() {
        return Math.min(first.getZ(), second.getZ());
    }

    public int maxZ() {
        return Math.max(first.getZ(), second.getZ());
    }

    public int width() {
        return span(minX(), maxX());
    }

    public int depth() {
        return span(minZ(), maxZ());
    }

    public long blockCount() {
        return (long) width() * depth();
    }

    public boolean contains(BlockPos pos) {
        return pos.getX() >= minX() && pos.getX() <= maxX()
                && pos.getZ() >= minZ() && pos.getZ() <= maxZ();
    }

    private static int span(int first, int second) {
        long span = Math.abs((long) second - first) + 1;
        if (span > Integer.MAX_VALUE) {
            throw new IllegalArgumentException("claim span is too large");
        }
        return (int) span;
    }
}
