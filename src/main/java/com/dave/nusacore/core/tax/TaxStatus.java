package com.dave.nusacore.core.tax;

/** Where one invoice stands at a given instant. */
public enum TaxStatus {
    /** Not yet due. */
    PENDING,

    /** Due and unpaid, still inside the grace period (GQ-050, GQ-059). */
    PAST_DUE,

    /** Due, unpaid, and past grace. A claim in this state is suspended; a guild is not (GQ-047, GQ-053). */
    OVERDUE,

    /** Nothing is owed any more. */
    PAID;

    /** True when the invoice is settled. */
    public boolean settled() {
        return this == PAID;
    }

    /** True when the payer is in arrears, whether or not grace has expired. */
    public boolean arrears() {
        return this == PAST_DUE || this == OVERDUE;
    }
}
