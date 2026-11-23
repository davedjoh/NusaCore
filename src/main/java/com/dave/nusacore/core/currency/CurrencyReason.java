package com.dave.nusacore.core.currency;

/** Stable ledger reasons. These are data identifiers, not player-facing text. */
public enum CurrencyReason {
    ADMIN_GRANT,
    QUEST_REWARD,
    REFERRAL_REWARD,
    TAX_CLAIM,
    TAX_GUILD,
    GUILD_PURCHASE,
    GUILD_CHANGE,
    GUILD_REFUND,
    /** Bringing a dead horse back (GQ-072). A sink: the Scrip leaves circulation. */
    REVIVAL_FEE,
    OTHER
}
