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
        long balanceAfter,
        long ledgerId) {
    public enum Status {
        APPLIED,
        REPLAYED,
        INSUFFICIENT_FUNDS,
        IDEMPOTENCY_CONFLICT,
        OVERFLOW
    }

    /**
     * @param ledgerId the {@code currency_transactions} row this mutation wrote, or 0 when it wrote none; the cache uses
     *     it to keep two commits in the order the database made them
     */
    public CurrencyMutationResult {
        Objects.requireNonNull(status, "status");
        Objects.requireNonNull(operationId, "operationId");
        Objects.requireNonNull(playerId, "playerId");
        if (balanceBefore < 0 || balanceAfter < 0) throw new IllegalArgumentException("Negative currency balance");
        if (ledgerId < 0) throw new IllegalArgumentException("Negative ledger id");
        if (status == Status.APPLIED && ledgerId == 0) {
            throw new IllegalArgumentException("An applied mutation must name the ledger row it wrote");
        }
        if (status == Status.APPLIED && ledgerId == 0) {
            throw new IllegalArgumentException("An applied mutation must name the ledger row it wrote");
        }
    }

    public boolean accepted() { return status == Status.APPLIED || status == Status.REPLAYED; }
    public boolean changed() { return status == Status.APPLIED; }
}
