package com.dave.nusacore.core.currency;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/** One bounded, idempotent change to a player's Scrip wallet. */
public record CurrencyMutation(
        UUID operationId,
        UUID playerId,
        long delta,
        CurrencyReason reason,
        String reference,
        Instant occurredAt) {
    public static final int MAX_REFERENCE = 128;

    public CurrencyMutation {
        Objects.requireNonNull(operationId, "operationId");
        Objects.requireNonNull(playerId, "playerId");
        Objects.requireNonNull(reason, "reason");
        Objects.requireNonNull(occurredAt, "occurredAt");
        if (delta == 0) throw new IllegalArgumentException("Currency delta cannot be zero");
        if (reference != null && reference.length() > MAX_REFERENCE) {
            throw new IllegalArgumentException("Currency reference exceeds " + MAX_REFERENCE);
        }
    }
}
