package com.dave.nusacore.core.currency;

/** Stable ledger reasons. These are data identifiers, not player-facing text. */
public enum CurrencyReason {
    ADMIN_GRANT,
    QUEST_REWARD,
    /** Scrip a publisher puts into escrow for a player contract. A sink until the contract completes. */
    QUEST_ESCROW,
    /** Escrow returned to the publisher when their contract is cancelled. */
    QUEST_ESCROW_REFUND,
    REFERRAL_REWARD,
    TAX_CLAIM,
    TAX_GUILD,
    GUILD_PURCHASE,
    GUILD_CHANGE,
    GUILD_REFUND,
    /** Bringing a dead horse back (GQ-072). A sink: the Scrip leaves circulation. */
    REVIVAL_FEE,
    /** Selling items to a shop NPC (GQ-028, GQ-064). A source: the shop creates the Scrip. */
    SHOP_SALE,
    /** Blocks of a claim above the free allowance. A sink: the Scrip leaves circulation. */
    CLAIM_PURCHASE,
    /** A claim purchase returned because the claim could not be written. */
    CLAIM_REFUND,
    /** Scrip leaving one player's wallet in a player-to-player payment. The matching TRANSFER_IN lands in the same commit. */
    TRANSFER_OUT,
    /** Scrip arriving in the receiver's wallet in a player-to-player payment. */
    TRANSFER_IN,
    OTHER
}
