package com.dave.nusacore.core.tax;

import java.time.Duration;
import java.time.Instant;
import java.util.Objects;

/**
 * One tax bill for one object in one cycle.
 *
 * <p>An invoice is issued once and then only accumulates payments. It is never rewritten to a different amount, so
 * the history of what was owed stays readable after the tariff changes; the same rule the guild refund follows
 * (GQ-014).
 *
 * <p>{@code paid} is the running total, so a partial payment is a real state rather than a rejected request. GQ-059
 * makes a partial payment explicitly not reset the grace period, which falls out of {@link TaxRules#status}: grace is
 * measured from the due date, not from the last payment.
 *
 * @param id the invoice identity, also the ledger reference
 * @param kind what is being taxed
 * @param objectKey the claim key for {@link TaxKind#ASSET}, the guild id for {@link TaxKind#CLAN}
 * @param payer who owes it, snapshotted at issue time
 * @param cycle the billing cycle this invoice belongs to, starting at 1
 * @param principal what the invoice asks for
 * @param paid how much of {@code principal} has been settled
 * @param issuedAt when the invoice was created
 * @param dueAt when it becomes overdue
 */
public record TaxInvoice(
        java.util.UUID id,
        TaxKind kind,
        String objectKey,
        java.util.UUID payer,
        int cycle,
        long principal,
        long paid,
        Instant issuedAt,
        Instant dueAt) {

    /** The longest object key accepted: a dimension-qualified claim key or a UUID. */
    public static final int MAX_OBJECT_KEY = 160;

    public TaxInvoice {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(payer, "payer");
        Objects.requireNonNull(issuedAt, "issuedAt");
        Objects.requireNonNull(dueAt, "dueAt");
        objectKey = objectKey == null ? "" : objectKey.trim();
        if (objectKey.isEmpty() || objectKey.length() > MAX_OBJECT_KEY) {
            throw new IllegalArgumentException("object key must be 1 to " + MAX_OBJECT_KEY + " characters");
        }
        if (cycle < 1) {
            throw new IllegalArgumentException("cycle must be at least 1");
        }
        if (principal < 0) {
            throw new IllegalArgumentException("principal cannot be negative");
        }
        if (paid < 0 || paid > principal) {
            throw new IllegalArgumentException("paid must be between 0 and the principal");
        }
        if (dueAt.isBefore(issuedAt)) {
            throw new IllegalArgumentException("an invoice cannot be due before it was issued");
        }
    }

    /** The amount still owed. */
    public long outstanding() {
        return principal - paid;
    }

    /** True when nothing is owed any more. */
    public boolean settled() {
        return outstanding() == 0;
    }

    /** This invoice with a payment applied, capped at the principal. */
    public TaxInvoice withPayment(long amount) {
        if (amount <= 0) {
            return this;
        }
        long next = Math.min(principal, paid + amount);
        return new TaxInvoice(id, kind, objectKey, payer, cycle, principal, next, issuedAt, dueAt);
    }

    /** When the grace period ends; after this instant an unpaid asset invoice suspends its claim (GQ-059). */
    public Instant graceEndsAt() {
        return dueAt.plus(TaxRules.GRACE);
    }

    /** This invoice's status at {@code now}. */
    public TaxStatus statusAt(Instant now) {
        return TaxRules.status(this, now);
    }

    /** How long until the invoice is due, or empty once it is. */
    public java.util.Optional<Duration> timeUntilDue(Instant now) {
        if (!now.isBefore(dueAt)) {
            return java.util.Optional.empty();
        }
        return java.util.Optional.of(Duration.between(now, dueAt));
    }
}
