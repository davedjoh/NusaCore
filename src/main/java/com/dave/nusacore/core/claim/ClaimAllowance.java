package com.dave.nusacore.core.claim;

import java.util.Objects;

/**
 * How much claim area a player gets for free, and what the rest costs.
 *
 * <p>The allowance is one area budget shared by every claim a player owns, in every dimension, rather than one free
 * claim. A player who owns 200 blocks and has a 256-block budget therefore has 56 blocks left before anything is
 * charged, whether that 200 is one plot or four.
 *
 * <p>There is deliberately no ceiling: a player who pays may claim as much as they like. The two numbers here are the
 * only claim prices the server has, and both come from {@code config/nusacore-claim.json}. A missing file or an
 * invalid value disables claiming instead of being guessed at, which is the same rule the shop, guild and tax
 * configs follow.
 *
 * @param freeBlocks the area a player may claim without paying, in blocks
 * @param pricePerBlock Scrip charged for each block above that allowance
 */
public record ClaimAllowance(long freeBlocks, long pricePerBlock) {
    /** The largest allowance accepted, so the arithmetic cannot overflow a wallet. */
    public static final long MAX_FREE_BLOCKS = 1_000_000_000L;

    /** The largest unit price accepted. */
    public static final long MAX_PRICE_PER_BLOCK = 1_000_000L;

    public ClaimAllowance {
        if (freeBlocks < 0 || freeBlocks > MAX_FREE_BLOCKS) {
            throw new IllegalArgumentException("freeBlocks must be between 0 and " + MAX_FREE_BLOCKS);
        }
        if (pricePerBlock < 0 || pricePerBlock > MAX_PRICE_PER_BLOCK) {
            throw new IllegalArgumentException("pricePerBlock must be between 0 and " + MAX_PRICE_PER_BLOCK);
        }
    }

    /**
     * The blocks of a new claim that fall outside the free allowance.
     *
     * @param alreadyOwned the player's claimed area before this claim, in blocks
     * @param newClaim the area of the claim being created, in blocks
     */
    public long chargeableBlocks(long alreadyOwned, long newClaim) {
        long freeRemaining = Math.max(0L, freeBlocks - Math.max(0L, alreadyOwned));
        return Math.max(0L, newClaim - freeRemaining);
    }

    /** The Scrip owed for {@code chargeable} blocks. */
    public long price(long chargeable) {
        if (chargeable <= 0) {
            return 0L;
        }
        return Math.multiplyExact(chargeable, pricePerBlock);
    }

    /** The price of a claim, given what the player already owns. */
    public long priceOf(long alreadyOwned, long newClaim) {
        return price(chargeableBlocks(alreadyOwned, newClaim));
    }
}
