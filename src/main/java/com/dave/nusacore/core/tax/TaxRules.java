package com.dave.nusacore.core.tax;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * The tax rules as pure functions.
 *
 * <p>Nothing here reads a database or a game object. The repository calls these from inside its transaction, so the
 * same function a unit test exercises is the one that decides a live suspension.
 *
 * <p>The cycle and the grace period are constants, not configuration: GQ-051 fixes the cycle at 30 days and GQ-059
 * fixes grace at three. A server that wants a different cadence needs a new decision, not a config key.
 */
public final class TaxRules {

    /** One billing cycle (GQ-051). */
    public static final Duration CYCLE = Duration.ofDays(30);

    /** How long after the due date an unpaid claim keeps working (GQ-059). */
    public static final Duration GRACE = Duration.ofDays(3);

    private TaxRules() {
    }

    /**
     * The cycle an object is in at {@code now}, anchored to when it was created.
     *
     * <p>GQ-058 anchors the cycle to creation, so the first invoice is due one full cycle after the object appeared,
     * not on a shared calendar date. An object created less than one cycle ago is in cycle 0 and owes nothing yet.
     *
     * @return 0 before the first cycle elapses, otherwise 1, 2, 3...
     */
    public static int cycleAt(Instant createdAt, Instant now) {
        Objects.requireNonNull(createdAt, "createdAt");
        Objects.requireNonNull(now, "now");
        if (!now.isAfter(createdAt)) {
            return 0;
        }
        long elapsedSeconds = Duration.between(createdAt, now).getSeconds();
        return (int) (elapsedSeconds / CYCLE.getSeconds());
    }

    /** When the invoice for {@code cycle} was issued: one cycle after creation, times the cycle number. */
    public static Instant issueAt(Instant createdAt, int cycle) {
        Objects.requireNonNull(createdAt, "createdAt");
        if (cycle < 1) {
            throw new IllegalArgumentException("cycle must be at least 1");
        }
        return createdAt.plus(CYCLE.multipliedBy(cycle));
    }

    /** When that invoice falls due. It is due the moment it is issued; grace runs from here. */
    public static Instant dueAt(Instant createdAt, int cycle) {
        return issueAt(createdAt, cycle);
    }

    /**
     * The status of one invoice.
     *
     * <p>A partial payment does not move the clock, which is exactly GQ-059: grace is measured from the due date, so
     * paying a little does not buy more time.
     */
    public static TaxStatus status(TaxInvoice invoice, Instant now) {
        Objects.requireNonNull(invoice, "invoice");
        Objects.requireNonNull(now, "now");
        if (invoice.settled()) {
            return TaxStatus.PAID;
        }
        if (now.isBefore(invoice.dueAt())) {
            return TaxStatus.PENDING;
        }
        if (now.isBefore(invoice.graceEndsAt())) {
            return TaxStatus.PAST_DUE;
        }
        return TaxStatus.OVERDUE;
    }

    /**
     * Whether an object with these invoices is suspended right now.
     *
     * <p>GQ-047: a claim is suspended only when arrears remain after grace. GQ-048: full settlement restores it, so
     * one settled invoice cannot be outvoted by an older overdue one only when that older one is also settled. GQ-059:
     * a partial payment does not restore anything.
     *
     * @return true when any invoice for the object is {@link TaxStatus#OVERDUE}
     */
    public static boolean suspended(List<TaxInvoice> invoices, Instant now) {
        Objects.requireNonNull(invoices, "invoices");
        for (TaxInvoice invoice : invoices) {
            if (status(invoice, now) == TaxStatus.OVERDUE) {
                return true;
            }
        }
        return false;
    }

    /** The total still owed across a set of invoices. */
    public static long arrears(List<TaxInvoice> invoices) {
        Objects.requireNonNull(invoices, "invoices");
        long total = 0;
        for (TaxInvoice invoice : invoices) {
            total = Math.addExact(total, invoice.outstanding());
        }
        return total;
    }

    /**
     * A deterministic ledger operation id for one payment attempt.
     *
     * <p>Derived from the invoice and the amount that will have been paid once this attempt lands, so retrying the
     * same command produces the same id and the ledger refuses a second charge. Two genuinely different payments of
     * the same size in sequence still differ, because the running total differs.
     */
    public static UUID paymentOperationId(UUID invoiceId, long paidAfter) {
        Objects.requireNonNull(invoiceId, "invoiceId");
        String seed = "nusacore-tax-pay:" + invoiceId + ":" + paidAfter;
        return UUID.nameUUIDFromBytes(seed.getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }

    /**
     * A stable object key for a claim.
     *
     * <p>Uses the claim's own readable form so an invoice row names the object in a way a log can be read without a
     * join. The dimension is part of it, because the same chunk in two dimensions is two claims.
     */
    public static String objectKey(String dimension, int chunkX, int chunkZ) {
        Objects.requireNonNull(dimension, "dimension");
        return dimension + "@" + chunkX + "," + chunkZ;
    }
}
