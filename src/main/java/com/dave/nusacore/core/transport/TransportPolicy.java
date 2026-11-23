package com.dave.nusacore.core.transport;

/**
 * The transport licence price and cap, with every number supplied by the server.
 *
 * <p>No price has a default, for the same reason guild and tax prices have none: the decision log settles the shape
 * and not the number, and an open parameter must not be filled in silently. An unconfigured server refuses
 * {@code /transport register} with a message naming the missing setting.
 *
 * <p>{@code maxPerPlayer} exists because "protected from everyone else" is a strong property. Without a cap one player
 * could register a herd and leave unkillable animals all over the map. Zero means no cap, which is the honest default
 * for a server that has not decided one.
 *
 * @param licensePrice Scrip charged once per animal
 * @param maxPerPlayer how many animals one player may register, 0 for no limit
 */
public record TransportPolicy(long licensePrice, int maxPerPlayer) {

    /** The largest price accepted, so a config typo cannot overflow a wallet. */
    public static final long MAX_PRICE = 1_000_000_000L;

    /** The largest cap accepted. A list of animals is read by a human. */
    public static final int MAX_CAP = 512;

    public TransportPolicy {
        if (licensePrice < 0 || licensePrice > MAX_PRICE) {
            throw new IllegalArgumentException("licensePrice must be between 0 and " + MAX_PRICE);
        }
        if (maxPerPlayer < 0 || maxPerPlayer > MAX_CAP) {
            throw new IllegalArgumentException("maxPerPlayer must be between 0 and " + MAX_CAP);
        }
    }

    /** True when a price is set, so a licence can actually be sold. */
    public boolean priced() {
        return licensePrice > 0;
    }

    /** True when a cap is set. */
    public boolean capped() {
        return maxPerPlayer > 0;
    }

    /** True when this player may register one more animal. */
    public boolean withinCap(int alreadyRegistered) {
        return !capped() || alreadyRegistered < maxPerPlayer;
    }

    /** A policy that sells nothing, used before configuration is read. */
    public static TransportPolicy none() {
        return new TransportPolicy(0, 0);
    }

    /** True when no price is set. */
    public boolean unconfigured() {
        return !priced();
    }

    /** Guard used by config parsing, kept here so both sides share one bound. */
    public static boolean validPrice(long value) {
        return value >= 0 && value <= MAX_PRICE;
    }

    /** Guard used by config parsing. */
    public static boolean validCap(int value) {
        return value >= 0 && value <= MAX_CAP;
    }
}
