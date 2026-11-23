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
    /** A one-time transport licence (GQ-066, GQ-071). A sink, like tax. */
    TRANSPORT_LICENSE,
    OTHER
}
