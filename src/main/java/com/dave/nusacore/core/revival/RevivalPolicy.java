package com.dave.nusacore.core.revival;

/**
 * The horse revival fee, with the number supplied by the server.
 *
 * <p>GQ-072 settles transport as a revival fee rather than a recurring bill. The reason is that revival is the one
 * transport event that repeats naturally: a horse dies, the player brings it back, and that is a moment where they are
 * already paying — {@code icys-better-horses} charges ten XP levels and twenty bond. Charging Scrip at the same moment
 * is a sink that needs no billing cycle, no suspension rule, and no accounting for a dead animal.
 *
 * <p>No price has a default, for the same reason every other price in this mod has none: the decision log settles the
 * shape and not the number, and an open parameter must not be filled in silently.
 *
 * @param revivalPrice Scrip charged to bring one horse back
 */
public record RevivalPolicy(long revivalPrice) {

    /** The largest price accepted, so a config typo cannot overflow a wallet. */
    public static final long MAX_PRICE = 1_000_000_000L;

    public RevivalPolicy {
        if (revivalPrice < 0 || revivalPrice > MAX_PRICE) {
            throw new IllegalArgumentException("revivalPrice must be between 0 and " + MAX_PRICE);
        }
    }

    /** True when a price is set, so a revival is actually charged. */
    public boolean priced() {
        return revivalPrice > 0;
    }

    /** A policy that charges nothing, used before configuration is read. */
    public static RevivalPolicy none() {
        return new RevivalPolicy(0);
    }

    /** True when no price is set, so revivals are free. */
    public boolean free() {
        return !priced();
    }

    /** Guard used by config parsing, kept here so both sides share one bound. */
    public static boolean validPrice(long value) {
        return value >= 0 && value <= MAX_PRICE;
    }
}
