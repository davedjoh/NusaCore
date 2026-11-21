package com.dave.nusacore.core.currency;

import java.util.Objects;
import java.util.UUID;

/** Durable outcome of a currency mutation, including safe retry information. */
public record CurrencyMutationResult(
        Status status,
        UUID operationId,
        UUID playerId,
        long delta,
        long balanceBefore,
        long balanceAfter) {
    public enum Status {
        APPLIED,
        REPLAYED,
        INSUFFICIENT_FUNDS,
        IDEMPOTENCY_CONFLICT,
        OVERFLOW
    }

    public CurrencyMutationResult {
        Objects.requireNonNull(status, "status");
        Objects.requireNonNull(operationId, "operationId");
        Objects.requireNonNull(playerId, "playerId");
        if (balanceBefore < 0 || balanceAfter < 0) throw new IllegalArgumentException("Negative currency balance");
    }

    public boolean accepted() { return status == Status.APPLIED || status == Status.REPLAYED; }
    public boolean changed() { return status == Status.APPLIED; }
}
