package com.dave.nusacore.core.tax;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * One thing the tax engine can bill.
 *
 * <p>The engine does not know what a claim or a guild is. The server gathers these from the claim and guild caches and
 * hands them in, so the repository can decide inside its transaction which of them has come due, and the tax layer
 * never reaches into another module's storage.
 *
 * @param kind which tax applies
 * @param objectKey the stable identity the invoice is keyed by
 * @param payer who owes it
 * @param createdAt when the object appeared, which anchors its cycle (GQ-058)
 * @param distanceBlocks how far the object is from the lobby anchor, in blocks; ignored when
 *     {@code pricing} is {@link Pricing#BELT}
 * @param pricing how an asset claim is priced
 */
public record TaxableObject(TaxKind kind, String objectKey, UUID payer, Instant createdAt, long distanceBlocks,
        Pricing pricing) {

    /**
     * How an asset claim is priced.
     *
     * <p>The ring measures the walk from the lobby, which only exists in the Overworld. A claim in another dimension
     * has no meaningful distance, so it is billed at the belt floor instead of a distance that would price something
     * else (GQ-065 leaves cross-dimension billing open; the floor is the chosen default).
     */
    public enum Pricing {
        /** The distance ring around the lobby. */
        RING,
        /** The cheapest ring, for a dimension where distance from the lobby means nothing. */
        BELT
    }

    public TaxableObject {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(payer, "payer");
        Objects.requireNonNull(createdAt, "createdAt");
        Objects.requireNonNull(pricing, "pricing");
        objectKey = objectKey == null ? "" : objectKey.trim();
        if (objectKey.isEmpty()) {
            throw new IllegalArgumentException("object key is required");
        }
        if (distanceBlocks < 0) {
            throw new IllegalArgumentException("distance cannot be negative");
        }
        if (pricing == Pricing.BELT && kind != TaxKind.ASSET) {
            throw new IllegalArgumentException("only asset tax can be priced by the belt");
        }
    }

    /** A distance-priced object, which is every claim in the Overworld and every guild. */
    public TaxableObject(TaxKind kind, String objectKey, UUID payer, Instant createdAt, long distanceBlocks) {
        this(kind, objectKey, payer, createdAt, distanceBlocks, Pricing.RING);
    }
}
