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
 * @param distanceBlocks how far the object is from the lobby anchor, in blocks; 0 for a kind that is not
 *     distance-priced
 */
public record TaxableObject(TaxKind kind, String objectKey, UUID payer, Instant createdAt, long distanceBlocks) {

    public TaxableObject {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(payer, "payer");
        Objects.requireNonNull(createdAt, "createdAt");
        objectKey = objectKey == null ? "" : objectKey.trim();
        if (objectKey.isEmpty()) {
            throw new IllegalArgumentException("object key is required");
        }
        if (distanceBlocks < 0) {
            throw new IllegalArgumentException("distance cannot be negative");
        }
    }
}
