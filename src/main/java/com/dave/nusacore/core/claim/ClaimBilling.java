package com.dave.nusacore.core.claim;

import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/**
 * The seam a claim purchase uses to move Scrip, so {@code core.claim} never depends on the economy module.
 *
 * <p>Charging happens before the claim row is written, and a failed write refunds. The operation id is derived from
 * the player and the claim key, so a retried request is answered from the ledger instead of moving money twice.
 */
public interface ClaimBilling {

    /** What happened to a charge. */
    enum Outcome {
        /** The Scrip was taken. */
        CHARGED,
        /** The wallet cannot cover the price; nothing was taken. */
        INSUFFICIENT_FUNDS,
        /** Storage refused or could not answer; nothing was taken. */
        FAILED
    }

    /**
     * Takes {@code amount} Scrip from {@code player}.
     *
     * @param operationId a deterministic id, so a retry cannot charge twice
     * @param reference what the ledger records, normally the claim key
     */
    CompletableFuture<Outcome> charge(UUID player, UUID operationId, long amount, String reference);

    /**
     * Returns {@code amount} Scrip after a claim write failed.
     *
     * <p>Best effort by design: a refund that cannot run is logged, because the alternative is refusing to tell the
     * player their claim failed. The refund carries its own deterministic id so a retried refund is also safe.
     */
    CompletableFuture<Outcome> refund(UUID player, UUID operationId, long amount, String reference);

    /** A billing seam that charges nothing, for a server without an economy or a test that is not about money. */
    static ClaimBilling free() {
        return new ClaimBilling() {
            @Override
            public CompletableFuture<Outcome> charge(UUID player, UUID operationId, long amount, String reference) {
                return CompletableFuture.completedFuture(Outcome.CHARGED);
            }

            @Override
            public CompletableFuture<Outcome> refund(UUID player, UUID operationId, long amount, String reference) {
                return CompletableFuture.completedFuture(Outcome.CHARGED);
            }
        };
    }
}
