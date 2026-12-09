package com.dave.nusacore.core.claim;

import com.dave.nusacore.core.currency.CurrencyHudState;
import com.dave.nusacore.core.quest.QuestHudState;
import com.dave.nusacore.core.quest.QuestTracker;

import java.util.List;

/**
 * Latest sidebar snapshot for this connection. Land fields are only rendered if {@link #describes} matches the
 * current chunk; the wallet and the quest tracker belong to the player and are not tied to the chunk.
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
    private QuestHudState questState = QuestHudState.HIDDEN;
    private List<QuestTracker.Tracked> quests = List.of();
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
    public QuestHudState questState() { return questState; }
    public List<QuestTracker.Tracked> quests() { return quests; }

    /** A snapshot from before the quest tracker joined the sidebar; it carries a hidden tracker. */
    public boolean accept(String dimension, int x, int z, ClaimMenuView.Status status, String detail, int owned,
            CurrencyHudState currencyState, long scripBalance) {
        return accept(dimension, x, z, status, detail, owned, currencyState, scripBalance, QuestHudState.HIDDEN,
                List.of());
    }

    /**
     * Stores a snapshot for rendering after the client has checked its connection and protocol.
     *
     * @return true when the answer was applied and should be redrawn
     */
    public boolean accept(String dimension, int x, int z, ClaimMenuView.Status status, String detail, int owned,
            CurrencyHudState currencyState, long scripBalance, QuestHudState questState,
            List<QuestTracker.Tracked> quests) {
        if (status == null) return false;
        String nextDetail = detail == null ? "" : detail;
        int nextOwned = Math.max(0, owned);
        var nextCurrencyState = currencyState == null ? CurrencyHudState.HIDDEN : currencyState;
        long nextBalance = nextCurrencyState == CurrencyHudState.READY ? Math.max(0L, scripBalance) : 0L;
        var nextQuestState = questState == null ? QuestHudState.HIDDEN : questState;
        List<QuestTracker.Tracked> nextQuests = nextQuestState == QuestHudState.READY && quests != null
                ? List.copyOf(quests) : List.of();
        if (has && this.dimension.equals(dimension) && this.chunkX == x && this.chunkZ == z
                && this.status == status && this.detail.equals(nextDetail) && this.ownedClaimCount == nextOwned
                && this.currencyState == nextCurrencyState && this.scripBalance == nextBalance
                && this.questState == nextQuestState && this.quests.equals(nextQuests)) return false;
        this.dimension = dimension;
        this.chunkX = x;
        this.chunkZ = z;
        this.status = status;
        this.detail = nextDetail;
        this.ownedClaimCount = nextOwned;
        this.currencyState = nextCurrencyState;
        this.scripBalance = nextBalance;
        this.questState = nextQuestState;
        this.quests = nextQuests;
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
        questState = QuestHudState.HIDDEN;
        quests = List.of();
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
