package com.dave.nusacore.core.claim;

import java.util.Objects;
import java.util.regex.Pattern;

/**
 * Claim identity: one dimension plus one inclusive, full-height block rectangle.
 *
 * <p>The dimension is a first-class part of the key and is stored as its namespaced identifier, never folded into a
 * packed coordinate. The same rectangle coordinates in the Nether and the Overworld are two different claims.
 *
 * <p>A rectangle is bounded to {@link ClaimArea#MAX_BLOCK_SPAN} blocks per axis. The bound is what keeps a claim a
 * plot rather than a country, and it is enforced here so a malformed key cannot reach the database and an unreadable
 * row fails as a domain result instead of a driver exception.
 *
 * <p>{@link #chunkX()} and {@link #chunkZ()} are the chunk that contains the minimum corner. They exist because the
 * HUD, the menu and the tax invoices still describe a claim by one chunk; they are a display convenience, never the
 * identity.
 */
public record ClaimKey(String dimension, int minX, int minZ, int maxX, int maxZ) {
    /** Longest identifier accepted, generous enough for a datapack dimension such as {@code mypack:deep_caverns}. */
    public static final int MAX_DIMENSION_LENGTH = 128;

    /** {@code namespace:path}, limited to the characters Minecraft allows in a resource location. */
    private static final Pattern DIMENSION = Pattern.compile("[a-z0-9_.-]+:[a-z0-9_./-]+");

    public ClaimKey {
        Objects.requireNonNull(dimension, "dimension");
        if (dimension.length() > MAX_DIMENSION_LENGTH || !DIMENSION.matcher(dimension).matches()) {
            throw new IllegalArgumentException("dimension must be a namespaced identifier, got: " + dimension);
        }
        if (maxX < minX || maxZ < minZ
                || (long) maxX - minX >= ClaimArea.MAX_BLOCK_SPAN
                || (long) maxZ - minZ >= ClaimArea.MAX_BLOCK_SPAN) {
            throw new IllegalArgumentException("claim axes must span 1 to " + ClaimArea.MAX_BLOCK_SPAN + " blocks");
        }
    }

    /** A one-block claim, which is the smallest rectangle the model allows. */
    public static ClaimKey at(String dimension, int x, int z) {
        return new ClaimKey(dimension, x, z, x, z);
    }

    /**
     * The rectangle through two corners given in any order, the way a player clicks them.
     *
     * <p>The constructor stays strict about {@code max >= min}; this factory is the one place that turns a pair of
     * clicked corners into that shape, so a player who starts in the north-west and ends in the south-east gets the
     * same plot as one who clicks the other way round.
     */
    public static ClaimKey between(String dimension, int x1, int z1, int x2, int z2) {
        return new ClaimKey(dimension, Math.min(x1, x2), Math.min(z1, z2), Math.max(x1, x2), Math.max(z1, z2));
    }

    /** The exact rectangle of one vanilla chunk, for callers that only ever think in chunks. */
    public static ClaimKey fromChunk(String dimension, int chunkX, int chunkZ) {
        int x = Math.multiplyExact(chunkX, 16);
        int z = Math.multiplyExact(chunkZ, 16);
        return new ClaimKey(dimension, x, z, Math.addExact(x, 15), Math.addExact(z, 15));
    }

    /** The chunk containing the minimum corner. Display only: a claim may span several chunks. */
    public int chunkX() {
        return Math.floorDiv(minX, 16);
    }

    /** The chunk containing the minimum corner. Display only: a claim may span several chunks. */
    public int chunkZ() {
        return Math.floorDiv(minZ, 16);
    }

    public boolean contains(int x, int z) {
        return x >= minX && x <= maxX && z >= minZ && z <= maxZ;
    }

    /** True when the two rectangles share at least one block in the same dimension. */
    public boolean overlaps(ClaimKey other) {
        return dimension.equals(other.dimension)
                && minX <= other.maxX && maxX >= other.minX
                && minZ <= other.maxZ && maxZ >= other.minZ;
    }

    /** Width times depth, in blocks. */
    public long blockCount() {
        return (long) (maxX - minX + 1) * (maxZ - minZ + 1);
    }

    /** Readable form for logs and test failures. */
    @Override
    public String toString() {
        return dimension + "@" + minX + "," + minZ + ".." + maxX + "," + maxZ;
    }
}
