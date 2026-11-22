package com.dave.nusacore.core.tax;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * One tax intent, before any rule has been applied.
 *
 * <p>A request carries only what the caller supplied. Who owes what, whether the payer may pay, and whether a claim
 * is suspended are all decided inside the write transaction against the state that is about to change, so a request
 * can be retried against fresh state without the caller having decided anything from a stale snapshot.
 */
public sealed interface TaxRequest {

    /**
     * Issue every invoice that has come due.
     *
     * <p>Idempotent: the invoice key is (kind, object, cycle), so a second run in the same cycle issues nothing. The
     * scheduler calls this; so does {@code /tax issue} for an administrator who does not want to wait.
     */
    record IssueDue(Instant now) implements TaxRequest {
        public IssueDue {
            Objects.requireNonNull(now, "now");
        }
    }

    /**
     * Pay towards one invoice.
     *
     * <p>{@code amount} is capped at the outstanding balance, so an overpayment settles the invoice instead of
     * failing. {@code operationId} makes the attempt idempotent.
     */
    record Pay(UUID actor, UUID invoiceId, long amount, UUID operationId) implements TaxRequest {
        public Pay {
            Objects.requireNonNull(actor, "actor");
            Objects.requireNonNull(invoiceId, "invoiceId");
            Objects.requireNonNull(operationId, "operationId");
            if (amount < 1) {
                throw new IllegalArgumentException("payment amount must be at least 1");
            }
        }
    }

    /**
     * Turn autodebit on or off for one kind of tax.
     *
     * <p>GQ-045 makes manual payment the default and autodebit a separate opt-in; GQ-049 keeps an enabled autodebit
     * running while the payer is offline. The setting is per payer and per kind, because a player may want their
     * claim paid automatically but not their guild.
     */
    record SetAutodebit(UUID actor, TaxKind kind, boolean enabled) implements TaxRequest {
        public SetAutodebit {
            Objects.requireNonNull(actor, "actor");
            Objects.requireNonNull(kind, "kind");
        }
    }

    /** Attempt an autodebit for every unpaid invoice whose payer enabled it. Called by the scheduler. */
    record RunAutodebit(Instant now) implements TaxRequest {
        public RunAutodebit {
            Objects.requireNonNull(now, "now");
        }
    }
}
