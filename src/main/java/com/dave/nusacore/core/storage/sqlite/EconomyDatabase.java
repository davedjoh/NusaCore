package com.dave.nusacore.core.storage.sqlite;

/**
 * The one database file that holds the economy: Scrip wallets, the transaction ledger, and guilds.
 *
 * <p>Guilds live in the same file as the wallet on purpose. GQ-026 requires a guild purchase to be atomic and
 * auditable, and a purchase both debits a wallet and inserts a guild. Two files would mean two transactions and a
 * compensating refund for every failure between them; one file means the debit, the ledger entry, the guild row, and
 * the owner row commit together.
 *
 * <p>The file name is historical and is kept so an existing server keeps its wallet. It is not renamed.
 */
public final class EconomyDatabase {
    /** The file name inside the world's {@code data} directory. */
    public static final String FILE_NAME = "nusacore-currency.db";

    private EconomyDatabase() {
    }
}
