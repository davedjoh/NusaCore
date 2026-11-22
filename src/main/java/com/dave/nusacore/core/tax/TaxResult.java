package com.dave.nusacore.core.tax;

import java.util.Objects;

/**
 * The outcome of one tax request.
 *
 * <p>A refusal is a decision, not an exception. {@link #amount()} carries the figure the answer needs to be rendered:
 * the amount paid, the amount still owed, or the price of the invoice that was just issued.
 */
public record TaxResult(Status status, TaxInvoice invoice, long amount, String detail) {

    public TaxResult {
        Objects.requireNonNull(status, "status");
    }

    /** A refusal with no invoice and no figure. */
    public static TaxResult of(Status status) {
        return new TaxResult(status, null, 0L, null);
    }

    /** A refusal that names one piece of text, such as an invoice id or a missing setting. */
    public static TaxResult of(Status status, String detail) {
        return new TaxResult(status, null, 0L, detail);
    }

    /** A decision that names an invoice and a figure. */
    public static TaxResult invoice(Status status, TaxInvoice invoice, long amount) {
        return new TaxResult(status, Objects.requireNonNull(invoice, "invoice"), amount, null);
    }

    /** A decision with only a count, such as how many invoices were issued. */
    public static TaxResult count(Status status, long amount) {
        return new TaxResult(status, null, amount, null);
    }

    /** True when something durable changed. */
    public boolean changed() {
        return status.changed();
    }

    /** Every decision a tax request can reach. */
    public enum Status {
        // --- accepted, with a change ---
        ISSUED(true),
        PAID(true),
        SETTLED(true),
        AUTODEBIT_ENABLED(true),
        AUTODEBIT_DISABLED(true),
        AUTODEBIT_RAN(true),

        // --- refused, nothing changed ---
        NOT_READY(false),
        STORAGE_ERROR(false),
        /** The invoice id is unknown. */
        UNKNOWN_INVOICE(false),
        /** The invoice is already settled. */
        ALREADY_PAID(false),
        /** The payer's wallet cannot cover the requested amount. */
        INSUFFICIENT_FUNDS(false),
        /** The actor does not own the invoice and is not an administrator. */
        NOT_PAYER(false),
        /** The tax policy has no price configured, so nothing can be issued. */
        NOT_CONFIGURED(false),
        /** An invoice already exists for this object and cycle. */
        ALREADY_ISSUED(false),
        /** A payment amount of 0 or less. */
        AMOUNT_INVALID(false);

        private final boolean changed;

        Status(boolean changed) {
            this.changed = changed;
        }

        /** True when this status means a durable change happened. */
        public boolean changed() {
            return changed;
        }
    }
}
