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

    /**
     * Serialises schema migration across the five economy modules.
     *
     * <p>They open this one file on five threads at once when a world starts. On a world that already has its tables
     * that is harmless, but on a **new** world the first connection has to switch the file into WAL mode, which needs
     * an exclusive lock; the other four fail with {@code SQLITE_BUSY} before any busy handler is in place and their
     * module stays offline for the session. A process-wide lock removes the race instead of tuning around it, and
     * migration only runs at startup, so serialising it costs nothing.
     *
     * <p>A database-level lock is kept as well ({@code BEGIN IMMEDIATE} in each schema) so a second process on the same
     * file would still be safe.
     */
    public static final Object MIGRATION_LOCK = new Object();

    private EconomyDatabase() {
    }
}
