package com.dave.nusacore.core.claim;

/**
 * Client-side gate for chip updates. A chip snapshot may only replace an older answer for the same chunk, and only
 * while the player still stands there; any older packet that arrives late is dropped instead of flickering the chip
 * back to a chunk the player already left.
 */
public final class ClaimHudState {
    private String dimension = "";
    private int chunkX = Integer.MIN_VALUE;
    private int chunkZ = Integer.MIN_VALUE;
    private ClaimMenuView.Status status;
    private String detail = "";
    private int ownedClaimCount;
    private boolean has;

    /** True when the client holds any chip answer at all. */
    public boolean hasAnswer() { return has; }

    public String dimension() { return dimension; }
    public int chunkX() { return chunkX; }
    public int chunkZ() { return chunkZ; }
    public ClaimMenuView.Status status() { return status; }
    public String detail() { return detail; }
    public int ownedClaimCount() { return ownedClaimCount; }

    /**
     * Accepts a chip answer for the chunk the player is currently in.
     *
     * @return true when the answer was applied and should be redrawn
     */
    public boolean accept(String dimension, int x, int z, ClaimMenuView.Status status, String detail, int owned) {
        if (status == null) return false;
        if (has && this.dimension.equals(dimension) && this.chunkX == x && this.chunkZ == z
                && this.status == status && this.detail.equals(detail) && this.ownedClaimCount == owned) {
            return false;   // identical answer, nothing to redraw
        }
        this.dimension = dimension;
        this.chunkX = x;
        this.chunkZ = z;
        this.status = status;
        this.detail = detail == null ? "" : detail;
        this.ownedClaimCount = Math.max(0, owned);
        this.has = true;
        return true;
    }

    /** Forgets the answer, for a disconnect or a dimension change the server has not confirmed yet. */
    public void reset() {
        dimension = "";
        chunkX = Integer.MIN_VALUE;
        chunkZ = Integer.MIN_VALUE;
        status = null;
        detail = "";
        ownedClaimCount = 0;
        has = false;
    }

    /**
     * True when a later snapshot for the given chunk still describes where the player is. A chip for another chunk
     * is stale by definition and must not be drawn over the live world.
     */
    public boolean describes(String liveDimension, int liveX, int liveZ) {
        return has && dimension.equals(liveDimension) && chunkX == liveX && chunkZ == liveZ;
    }
}