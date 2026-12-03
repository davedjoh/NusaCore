package com.dave.nusacore.core.currency;

import java.util.Objects;
import java.util.UUID;

/**
 * Durable outcome of a transfer, carrying both wallets so a caller never has to guess what the other side did.
 *
 * <p>{@link Status#APPLIED} and {@link Status#REPLAYED} are the only statuses where the Scrip moved exactly once.
 * {@code INSUFFICIENT_FUNDS} and {@code OVERFLOW} leave both wallets untouched; their before and after values are
 * equal because nothing was written.
 */
public record CurrencyTransferResult(
        Status status,
        UUID operationId,
        UUID fromPlayerId,
        UUID toPlayerId,
        long amount,
        long fromBalanceBefore,
        long fromBalanceAfter,
        long toBalanceBefore,
        long toBalanceAfter,
        long outLedgerId,
        long inLedgerId) {

    public enum Status {
        APPLIED,
        REPLAYED,
        INSUFFICIENT_FUNDS,
        OVERFLOW,
        IDEMPOTENCY_CONFLICT
    }

    public CurrencyTransferResult {
        Objects.requireNonNull(status, "status");
        Objects.requireNonNull(operationId, "operationId");
        Objects.requireNonNull(fromPlayerId, "fromPlayerId");
        Objects.requireNonNull(toPlayerId, "toPlayerId");
        if (amount <= 0) throw new IllegalArgumentException("Transfer amount must be positive");
        if (fromBalanceBefore < 0 || fromBalanceAfter < 0 || toBalanceBefore < 0 || toBalanceAfter < 0) {
            throw new IllegalArgumentException("Negative currency balance");
        }
        if (outLedgerId < 0 || inLedgerId < 0) throw new IllegalArgumentException("Negative ledger id");
        boolean written = status == Status.APPLIED;
        if (written && (outLedgerId == 0 || inLedgerId == 0)) {
            throw new IllegalArgumentException("An applied transfer must name both ledger rows it wrote");
        }
        if (!written && (outLedgerId != 0 || inLedgerId != 0)) {
            throw new IllegalArgumentException("Only an applied transfer wrote ledger rows");
        }
    }

    public boolean accepted() { return status == Status.APPLIED || status == Status.REPLAYED; }
    public boolean changed() { return status == Status.APPLIED; }
}
