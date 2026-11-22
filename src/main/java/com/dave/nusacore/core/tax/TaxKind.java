package com.dave.nusacore.core.tax;

/**
 * The kinds of tax v1 collects (GQ-061).
 *
 * <p>Company tax is deliberately absent: GQ-062 defers it. Transport tax is absent too, because GQ-066 fixes its
 * amount but not its mechanism, so there is nothing to invoice yet. Adding a kind here is a decision, not a refactor:
 * each one needs its own payer rule and its own suspension behaviour.
 */
public enum TaxKind {
    /**
     * Tax on a claim, paid by the claim owner from their personal wallet (GQ-043).
     *
     * <p>This is the only kind whose arrears suspend anything (GQ-046, GQ-047).
     */
    ASSET,

    /**
     * Tax on a guild, paid by the owner alone from their personal wallet (GQ-063).
     *
     * <p>Arrears never suspend a guild (GQ-053); the principal simply accumulates.
     */
    CLAN
}
