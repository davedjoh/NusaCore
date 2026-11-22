package com.dave.nusacore.core.tax;

/**
 * The asset and clan tariffs, with every price supplied by the server.
 *
 * <p>No price has a default. The decision log settles the <em>shape</em> of asset tax (GQ-065, GQ-068) but not its
 * numbers, so an unconfigured server issues no invoice instead of inventing one. That is the same rule
 * {@code GuildConfig} follows for the guild price.
 *
 * <h2>The ring</h2>
 *
 * <p>Distance is measured from the lobby/maincity anchor, the same point {@code /lobby} uses and {@code /setlobby}
 * moves. One block is one metre. The confirmed shape is a ring, not a slope:
 *
 * <pre>
 *   0 - 100 m          corePrice      the centre, most expensive
 *   100 m - 1 km       core -> belt   linear descent
 *   1 km - frontier    beltPrice      the cheap residential belt
 *   frontier + 1 km    belt -> peak   the frontier penalty ramps up
 *   beyond that        frontierPrice  capped, very expensive
 * </pre>
 *
 * <p>The direction is deliberate and was confirmed with the user on 2026-11-23: cheap land far out means a long walk
 * to the trading centre, which is the pacing the server wants. The frontier then stops the map from spreading without
 * limit, because beyond {@code frontierKm} the price is punishing rather than merely high.
 *
 * <p>The ramp width after the frontier is one kilometre, matching the width of the descent, so the curve has no
 * discontinuity a player can exploit by standing on the boundary. That width is a chosen detail, not a settled
 * decision, and is recorded as such in the decision log.
 *
 * @param corePrice the price inside {@link #CORE_RADIUS}
 * @param beltPrice the price across the cheap belt, and the floor of the curve
 * @param frontierPrice the capped price beyond the frontier
 * @param frontierKm where the cheap belt ends, 2 or 3 as the server chooses
 * @param clanPrice the flat amount a clan owner owes each cycle
 */
public record TaxPolicy(
        long corePrice,
        long beltPrice,
        long frontierPrice,
        int frontierKm,
        long clanPrice) {

    /** Inside this radius from the anchor the core price applies. */
    public static final int CORE_RADIUS = 100;

    /** The belt starts here, where the descent reaches the floor. */
    public static final int BELT_START = 1_000;

    /** How far past the frontier the penalty takes to reach its cap. */
    public static final int FRONTIER_RAMP = 1_000;

    /** The largest price any field accepts, so a typo cannot ask for an impossible sum. */
    public static final long MAX_PRICE = 1_000_000_000L;

    public TaxPolicy {
        requirePrice(corePrice, "corePrice");
        requirePrice(beltPrice, "beltPrice");
        requirePrice(frontierPrice, "frontierPrice");
        requirePrice(clanPrice, "clanPrice");
        if (frontierKm < 2 || frontierKm > 3) {
            throw new IllegalArgumentException("frontierKm must be 2 or 3, got " + frontierKm);
        }
        if (beltPrice > corePrice) {
            throw new IllegalArgumentException("beltPrice must not exceed corePrice; the belt is the cheap ring");
        }
        if (frontierPrice < beltPrice) {
            throw new IllegalArgumentException("frontierPrice must be at least beltPrice; the frontier is a penalty");
        }
    }

    /** The asset price for a claim {@code distanceBlocks} metres from the anchor. */
    public long assetPriceAt(long distanceBlocks) {
        if (distanceBlocks <= 0) {
            return corePrice;
        }
        if (distanceBlocks <= CORE_RADIUS) {
            return corePrice;
        }
        if (distanceBlocks <= BELT_START) {
            return lerp(corePrice, beltPrice, distanceBlocks - CORE_RADIUS, BELT_START - CORE_RADIUS);
        }
        long frontierStart = (long) frontierKm * 1_000L;
        if (distanceBlocks <= frontierStart) {
            return beltPrice;
        }
        long pastFrontier = distanceBlocks - frontierStart;
        if (pastFrontier >= FRONTIER_RAMP) {
            return frontierPrice;
        }
        return lerp(beltPrice, frontierPrice, pastFrontier, FRONTIER_RAMP);
    }

    /** The clan price for one cycle. Flat, because no clan size or wealth rule is decided. */
    public long clanPrice() {
        return clanPrice;
    }

    /** True when this policy can price anything at all. */
    public boolean priced() {
        return corePrice > 0 || beltPrice > 0 || frontierPrice > 0 || clanPrice > 0;
    }

    /**
     * Linear interpolation rounded down, so a price never overshoots the band it belongs to.
     *
     * @param from the value at {@code elapsed == 0}
     * @param to the value at {@code elapsed == span}
     * @param elapsed how far into the band, 0 to {@code span}
     * @param span the band width, greater than 0
     */
    private static long lerp(long from, long to, long elapsed, long span) {
        if (span <= 0) {
            return to;
        }
        long clamped = Math.max(0, Math.min(elapsed, span));
        long delta = to - from;
        return from + Math.floorDiv(delta * clamped, span);
    }

    private static void requirePrice(long price, String name) {
        if (price < 0 || price > MAX_PRICE) {
            throw new IllegalArgumentException(name + " must be between 0 and " + MAX_PRICE);
        }
    }

    /** Two policies are equal in shape when every field matches; used by tests and config reload checks. */
    public boolean sameShape(TaxPolicy other) {
        return other != null
                && corePrice == other.corePrice
                && beltPrice == other.beltPrice
                && frontierPrice == other.frontierPrice
                && frontierKm == other.frontierKm
                && clanPrice == other.clanPrice;
    }

    /** A policy that prices nothing, used before configuration is read. */
    public static TaxPolicy none() {
        return new TaxPolicy(0, 0, 0, 2, 0);
    }

    /** True when no price is set, so issuing an invoice would be meaningless. */
    public boolean unconfigured() {
        return !priced();
    }

    /** Guard used by config parsing, kept here so both sides share one bound. */
    public static boolean validFrontierKm(int value) {
        return value == 2 || value == 3;
    }

    /** Guard used by config parsing. */
    public static boolean validPrice(long value) {
        return value >= 0 && value <= MAX_PRICE;
    }
}
