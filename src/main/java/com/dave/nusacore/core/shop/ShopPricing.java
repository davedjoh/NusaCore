package com.dave.nusacore.core.shop;

import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;

/**
 * The bulk-price arithmetic: how far a seller's price has fallen, and what one sale pays.
 *
 * <p>This is a pure function of its inputs. It reads no clock, touches no storage, and has no state of its own, so the
 * rules in GQ-064, GQ-070 and GQ-074 can be tested without a database or a running server.
 *
 * <p>The penalty is stored as whole percentage points plus the instant it was last raised. Reading it decays it by
 * {@link BulkPricing#recoveryPercentPerHour()} for every whole hour that has passed, so recovery runs whether or not
 * the seller is online and whether or not they sell again — the reading the decision log proposed and left open.
 */
public final class ShopPricing {
    private ShopPricing() {
    }

    /**
     * The penalty in percentage points at {@code now}.
     *
     * @param stored the penalty last written, in percentage points
     * @param raisedAt when that penalty was last raised; {@code null} means it never was
     */
    public static int penaltyAt(int stored, Instant raisedAt, Instant now, BulkPricing pricing) {
        Objects.requireNonNull(pricing, "pricing");
        Objects.requireNonNull(now, "now");
        if (stored <= 0 || raisedAt == null) return 0;
        if (!now.isAfter(raisedAt)) return clamp(stored, pricing);
        long hours = Duration.between(raisedAt, now).toHours();
        if (hours <= 0) return clamp(stored, pricing);
        long recovered = hours * (long) pricing.recoveryPercentPerHour();
        return clamp((int) Math.max(0, stored - recovered), pricing);
    }

    /**
     * The price a single unit pays at a given penalty, never below the configured floor.
     *
     * <p>A display helper: the shop screen quotes a unit price from it, and the commands print prices through it. It is
     * deliberately <em>not</em> what a sale sums — see {@link #quote} for why flooring per unit broke the floor at a
     * price of one.
     */
    public static long unitPriceAt(long normalPrice, int penalty, BulkPricing pricing) {
        // The floor is a percentage of the normal price, not a cap on the penalty; clamping the wrong one made every
        // price sit at the floor.
        int effective = Math.max(pricing.floorPercent(), 100 - clamp(penalty, pricing));
        return Math.max(1, normalPrice * effective / 100);
    }

    /**
     * Prices one sale of {@code count} units.
     *
     * <p>The total is accumulated as a sum of percentages and divided by 100 <em>once</em>, at the end. That ordering is
     * the whole point: flooring each unit at one Scrip turned the 40% floor into a 100% floor for an item priced at 1,
     * so a stack of wheat could never fall in price. Summing first keeps GQ-074's rule literally true — every unit's
     * own percentage, never below the floor — and rounds the sale, not the unit.
     *
     * <p>A consequence worth knowing: splitting a sale can never pay more than selling the same units at once, because
     * rounding down once loses less than rounding down on every unit.
     *
     * @param catalog the shop's normal prices
     * @param pricing the bulk parameters
     * @param itemId the registry id being sold
     * @param count units, between 1 and {@link BulkPricing#MAX_UNITS}
     * @param penaltyBefore the seller's penalty at the moment of the sale
     * @return the quote, or empty when this shop does not buy the item
     */
    public static Optional<SaleQuote> quote(ShopCatalog catalog, BulkPricing pricing, String itemId, int count,
            int penaltyBefore) {
        Objects.requireNonNull(catalog, "catalog");
        Objects.requireNonNull(pricing, "pricing");
        Objects.requireNonNull(itemId, "itemId");
        if (count < 1 || count > BulkPricing.MAX_UNITS) {
            throw new IllegalArgumentException("a sale must be between 1 and " + BulkPricing.MAX_UNITS + " units");
        }
        java.util.OptionalLong price = catalog.price(itemId);
        if (price.isEmpty()) return Optional.empty();
        long normalPrice = price.getAsLong();

        int penalty = clamp(penaltyBefore, pricing);
        int maximum = pricing.maximumPenalty();
        long percentSum = 0;
        for (int unit = 1; unit <= count; unit++) {
            if (unit > pricing.threshold()) {
                penalty = Math.min(maximum, penalty + pricing.dropPercentPerUnit());
            }
            percentSum += Math.max(pricing.floorPercent(), 100 - penalty);
        }
        long total = normalPrice * percentSum / 100;
        long undiscounted = normalPrice * count;
        int effectivePercent = (int) Math.min(100, Math.max(0, total * 100 / undiscounted));
        return Optional.of(new SaleQuote(itemId, normalPrice, count, total, clamp(penaltyBefore, pricing),
                penalty, effectivePercent));
    }

    /** The penalty a sale leaves behind, without pricing every unit. */
    public static int penaltyAfter(int penaltyBefore, int unitsSold, BulkPricing pricing) {
        Objects.requireNonNull(pricing, "pricing");
        int aboveThreshold = Math.max(0, unitsSold - pricing.threshold());
        long raised = (long) clamp(penaltyBefore, pricing) + (long) aboveThreshold * pricing.dropPercentPerUnit();
        return (int) Math.min(pricing.maximumPenalty(), raised);
    }

    private static int clamp(int penalty, BulkPricing pricing) {
        int maximum = pricing.maximumPenalty();
        return Math.max(0, Math.min(maximum, penalty));
    }
}
