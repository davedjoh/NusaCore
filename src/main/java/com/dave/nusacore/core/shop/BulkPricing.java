package com.dave.nusacore.core.shop;

/**
 * The four numbers that decide what a bulk sale costs the seller (GQ-074).
 *
 * <p>None has a default. The decision log settles the shape and one set of values, but an open product parameter
 * must not be filled in silently, so a server that omits one gets a shop that buys nothing rather than a shop with a
 * guessed price. The loader names the missing key at startup.
 *
 * @param threshold units of one item in a single sale that are still sold at the normal price
 * @param dropPercentPerUnit how far the price falls for each unit above {@code threshold}
 * @param floorPercent the lowest the price may fall to, as a percentage of the normal price
 * @param recoveryPercentPerHour how fast the penalty fades, in percentage points per hour of real time
 */
public record BulkPricing(
        int threshold,
        int dropPercentPerUnit,
        int floorPercent,
        int recoveryPercentPerHour) {
    /** Most units one sale may carry, and the largest threshold worth configuring. */
    public static final int MAX_UNITS = 4096;

    public BulkPricing {
        if (threshold < 1 || threshold > MAX_UNITS) {
            throw new IllegalArgumentException("bulkThreshold must be between 1 and " + MAX_UNITS);
        }
        if (dropPercentPerUnit < 1 || dropPercentPerUnit > 100) {
            throw new IllegalArgumentException("bulkDropPercentPerUnit must be between 1 and 100");
        }
        if (floorPercent < 1 || floorPercent > 99) {
            throw new IllegalArgumentException("bulkFloorPercent must be between 1 and 99");
        }
        if (recoveryPercentPerHour < 0 || recoveryPercentPerHour > 100) {
            throw new IllegalArgumentException("bulkRecoveryPercentPerHour must be between 0 and 100");
        }
    }

    /** The most the price may ever fall, in percentage points. */
    public int maximumPenalty() {
        return 100 - floorPercent;
    }
}
