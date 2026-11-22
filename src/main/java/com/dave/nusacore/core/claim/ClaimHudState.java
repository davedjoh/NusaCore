package com.dave.nusacore.core.claim;

import com.dave.nusacore.core.currency.CurrencyHudState;

/**
 * Latest sidebar snapshot for this connection. Land fields are only rendered if {@link #describes} matches the
 * current chunk; the wallet belongs to the player and is not tied to the chunk.
 */
public final class ClaimHudState {
    private String dimension = "";
    private int chunkX = Integer.MIN_VALUE;
    private int chunkZ = Integer.MIN_VALUE;
    private ClaimMenuView.Status status;
    private String detail = "";
    private int ownedClaimCount;
    private CurrencyHudState currencyState = CurrencyHudState.HIDDEN;
    private long scripBalance;
    private boolean has;

    /** True when the client holds any sidebar answer at all. */
    public boolean hasAnswer() { return has; }

    public String dimension() { return dimension; }
    public int chunkX() { return chunkX; }
    public int chunkZ() { return chunkZ; }
    public ClaimMenuView.Status status() { return status; }
    public String detail() { return detail; }
    public int ownedClaimCount() { return ownedClaimCount; }
    public CurrencyHudState currencyState() { return currencyState; }
    public long scripBalance() { return scripBalance; }

    /**
     * Stores a snapshot for rendering after the client has checked its connection and protocol.
     *
     * @return true when the answer was applied and should be redrawn
     */
    public boolean accept(String dimension, int x, int z, ClaimMenuView.Status status, String detail, int owned,
            CurrencyHudState currencyState, long scripBalance) {
        if (status == null) return false;
        String nextDetail = detail == null ? "" : detail;
        int nextOwned = Math.max(0, owned);
        var nextCurrencyState = currencyState == null ? CurrencyHudState.HIDDEN : currencyState;
        long nextBalance = nextCurrencyState == CurrencyHudState.READY ? Math.max(0L, scripBalance) : 0L;
        if (has && this.dimension.equals(dimension) && this.chunkX == x && this.chunkZ == z
                && this.status == status && this.detail.equals(nextDetail) && this.ownedClaimCount == nextOwned
                && this.currencyState == nextCurrencyState && this.scripBalance == nextBalance) return false;
        this.dimension = dimension;
        this.chunkX = x;
        this.chunkZ = z;
        this.status = status;
        this.detail = nextDetail;
        this.ownedClaimCount = nextOwned;
        this.currencyState = nextCurrencyState;
        this.scripBalance = nextBalance;
        this.has = true;
        return true;
    }

    /** Forgets the answer after a disconnect or after the server clears the entire sidebar. */
    public void reset() {
        dimension = "";
        chunkX = Integer.MIN_VALUE;
        chunkZ = Integer.MIN_VALUE;
        status = null;
        detail = "";
        ownedClaimCount = 0;
        currencyState = CurrencyHudState.HIDDEN;
        scripBalance = 0L;
        has = false;
    }

    /**
     * True when a later snapshot for the given chunk still describes where the player is. A snapshot for another chunk
     * is stale by definition and must not be drawn over the live world.
     */
    public boolean describes(String liveDimension, int liveX, int liveZ) {
        return has && dimension.equals(liveDimension) && chunkX == liveX && chunkZ == liveZ;
    }
}
