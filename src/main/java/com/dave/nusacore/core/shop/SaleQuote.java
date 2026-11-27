package com.dave.nusacore.core.shop;

import java.util.Objects;

/**
 * What one sale would pay, unit by unit, before anything is taken from the player.
 *
 * <p>The price is marginal rather than flat: the first {@link BulkPricing#threshold()} units of an item are paid at the
 * seller's current price, and each unit after that is paid at the price its own extra penalty produces. That is the
 * literal reading of GQ-074 ("2% per unit above the threshold"), and it means the last unit of a sale is paid at
 * exactly the price the next sale will start from — the curve has no jump between one sale and the next.
 *
 * @param itemId the registry id sold
 * @param unitPrice the shop's normal price for one unit
 * @param count units sold, always between 1 and {@link BulkPricing#MAX_UNITS}
 * @param total Scrip the sale pays, already including every unit's own price
 * @param penaltyBefore the seller's penalty before this sale, in percentage points
 * @param penaltyAfter the penalty this sale leaves behind, clamped to the floor
 * @param effectivePercent the average percentage of the normal price the sale actually paid
 */
public record SaleQuote(
        String itemId,
        long unitPrice,
        int count,
        long total,
        int penaltyBefore,
        int penaltyAfter,
        int effectivePercent) {

    public SaleQuote {
        Objects.requireNonNull(itemId, "itemId");
        if (count < 1) throw new IllegalArgumentException("a sale needs at least one unit");
        if (unitPrice < 1) throw new IllegalArgumentException("unitPrice must be positive");
        if (total < 0) throw new IllegalArgumentException("total cannot be negative");
        if (penaltyBefore < 0 || penaltyAfter < 0) throw new IllegalArgumentException("penalty cannot be negative");
        if (effectivePercent < 0 || effectivePercent > 100) {
            throw new IllegalArgumentException("effectivePercent must be between 0 and 100");
        }
    }

    /** What the same units would have paid with no penalty at all, for the screen's comparison line. */
    public long undiscounted() {
        return unitPrice * count;
    }

    /** Scrip the penalty cost the seller on this sale. */
    public long withheld() {
        return undiscounted() - total;
    }
}
