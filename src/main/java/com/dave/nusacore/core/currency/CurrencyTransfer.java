package com.dave.nusacore.core.currency;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * One move of Scrip from one wallet to another, committed as a single operation.
 *
 * <p>A transfer writes two wallet balances and two ledger rows in one transaction. It is deliberately not two
 * {@link CurrencyMutation}s run one after another: a debit that commits and a credit that fails would destroy Scrip,
 * and the ledger would have no row that says so.
 *
 * <p>The ledger keeps {@code operation_id} unique per row, so the receiver's row carries an id derived from the
 * sender's. A retry therefore finds the sender's row, compares the whole intent, and replays the original result
 * instead of moving money twice.
 *
 * @param operationId the idempotency key for the whole transfer
 * @param fromPlayerId the wallet the Scrip leaves
 * @param toPlayerId the wallet the Scrip arrives in
 * @param amount how much moves; strictly positive
 * @param occurredAt the single timestamp both ledger rows carry
 */
public record CurrencyTransfer(
        UUID operationId,
        UUID fromPlayerId,
        UUID toPlayerId,
        long amount,
        Instant occurredAt) {

    public CurrencyTransfer {
        Objects.requireNonNull(operationId, "operationId");
        Objects.requireNonNull(fromPlayerId, "fromPlayerId");
        Objects.requireNonNull(toPlayerId, "toPlayerId");
        Objects.requireNonNull(occurredAt, "occurredAt");
        if (fromPlayerId.equals(toPlayerId)) throw new IllegalArgumentException("A transfer needs two players");
        if (amount <= 0) throw new IllegalArgumentException("Transfer amount must be positive");
    }

    /** The sender's ledger row. Its reference names the receiver, so a row read alone still tells the whole pair. */
    public CurrencyMutation outbound() {
        return new CurrencyMutation(operationId, fromPlayerId, -amount, CurrencyReason.TRANSFER_OUT,
                "to:" + toPlayerId, occurredAt);
    }

    /** The receiver's ledger row. */
    public CurrencyMutation inbound() {
        return new CurrencyMutation(inboundOperationId(), toPlayerId, amount, CurrencyReason.TRANSFER_IN,
                "from:" + fromPlayerId, occurredAt);
    }

    /**
     * The stable second id for the receiver's row.
     *
     * <p>Name-based so the same transfer always derives the same id, including after a restart. The ledger's unique
     * constraint is then the guard that keeps a half-understood retry from writing a second credit.
     */
    public UUID inboundOperationId() {
        return UUID.nameUUIDFromBytes(("nusacore/transfer-in/" + operationId).getBytes(StandardCharsets.UTF_8));
    }
}
