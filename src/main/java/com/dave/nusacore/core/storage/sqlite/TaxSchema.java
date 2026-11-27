package com.dave.nusacore.core.storage.sqlite;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;

/**
 * The tax schema, versioned and applied in order, inside the economy database.
 *
 * <p>Tax lives with the wallet and ledger for the same reason guilds do: paying an invoice debits a wallet and writes a
 * ledger row, and those must commit together (GQ-026, GQ-052). The claims themselves stay in their own database, which
 * is why suspension is published to protection after the financial commit rather than joined across files.
 *
 * <p>The version is recorded per module in {@code nusacore_schema}, so the wallet's {@code PRAGMA user_version} is
 * untouched and each module can grow on its own.
 *
 * <p>The constraints mirror the domain:
 * <ul>
 *   <li>{@code kind} is {@code ASSET} or {@code CLAN}; company tax is deferred (GQ-062).</li>
 *   <li>{@code paid} never exceeds {@code principal}, so a settled invoice cannot hold a phantom credit.</li>
 *   <li>an invoice is unique per kind, object, and cycle, which is what makes issuing idempotent.</li>
 * </ul>
 */
public final class TaxSchema {
    /** The version this build writes and expects. Bump it only together with a new migration below. */
    public static final int CURRENT_VERSION = 1;

    /** Module name recorded in {@code nusacore_schema}. */
    public static final String MODULE = "tax";

    private static final String VERSIONS_TABLE = "nusacore_schema";

    private static final List<List<String>> MIGRATIONS = List.of(
            // Version 1: invoices and per-payer autodebit settings.
            List.of(
                    """
                    CREATE TABLE tax_invoices (
                        id          TEXT PRIMARY KEY CHECK (length(id) = 36),
                        kind        TEXT NOT NULL CHECK (kind IN ('ASSET', 'CLAN')),
                        object_key  TEXT NOT NULL CHECK (length(object_key) BETWEEN 1 AND 160),
                        payer_uuid  TEXT NOT NULL CHECK (length(payer_uuid) = 36),
                        cycle       INTEGER NOT NULL CHECK (typeof(cycle) = 'integer' AND cycle >= 1),
                        principal   INTEGER NOT NULL CHECK (typeof(principal) = 'integer' AND principal >= 0),
                        paid        INTEGER NOT NULL DEFAULT 0
                                    CHECK (typeof(paid) = 'integer' AND paid >= 0),
                        issued_at   TEXT NOT NULL,
                        due_at      TEXT NOT NULL,
                        UNIQUE (kind, object_key, cycle),
                        CHECK (paid <= principal),
                        CHECK (due_at >= issued_at)
                    )
                    """,
                    "CREATE INDEX tax_invoices_payer ON tax_invoices (payer_uuid)",
                    """
                    CREATE TABLE tax_autodebit (
                        payer_uuid TEXT NOT NULL CHECK (length(payer_uuid) = 36),
                        kind       TEXT NOT NULL CHECK (kind IN ('ASSET', 'CLAN')),
                        PRIMARY KEY (payer_uuid, kind)
                    )
                    """));

    private TaxSchema() {
    }

    /** The statements for one target version, for tests and for {@link #apply}. */
    public static List<String> migration(int targetVersion) {
        if (targetVersion < 1 || targetVersion > CURRENT_VERSION) {
            throw new IllegalArgumentException("no tax migration to version " + targetVersion);
        }
        return MIGRATIONS.get(targetVersion - 1);
    }

    /**
     * Brings the tax tables up to {@link #CURRENT_VERSION}.
     *
     * <p>The currency schema is applied first because paying an invoice writes the wallet and the ledger in the same
     * transaction as the invoice row. Both schemas are idempotent, so opening in either order is safe.
     *
     * <p>The version is read inside the write transaction, not before it. On a new world every economy module opens
     * this file at once; a read outside the lock lets two of them both see version 0 and run the same
     * {@code CREATE TABLE}, and the loser goes offline for the session.
     */
    public static void apply(Connection connection) throws SQLException {
        CurrencySchema.apply(connection);
        boolean autoCommit = connection.getAutoCommit();
        connection.setAutoCommit(false);
        try {
            try (Statement statement = connection.createStatement()) {
                statement.execute("CREATE TABLE IF NOT EXISTS " + VERSIONS_TABLE
                        + " (module TEXT PRIMARY KEY, version INTEGER NOT NULL)");
            }
            int version = readVersion(connection);
            if (version > CURRENT_VERSION) {
                throw new SQLException("tax database schema version " + version
                        + " is newer than this build supports (" + CURRENT_VERSION + ")");
            }
            if (version < CURRENT_VERSION) {
                for (int target = version + 1; target <= CURRENT_VERSION; target++) {
                    try (Statement statement = connection.createStatement()) {
                        for (String sql : migration(target)) {
                            statement.execute(sql);
                        }
                    }
                }
                writeVersion(connection, CURRENT_VERSION);
            }
            connection.commit();
        } catch (SQLException failure) {
            connection.rollback();
            throw failure;
        } finally {
            connection.setAutoCommit(autoCommit);
        }
    }

    /** The tax schema version recorded in this database, or 0 when the module has never been applied. */
    public static int readVersion(Connection connection) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT version FROM " + VERSIONS_TABLE + " WHERE module = ?")) {
            statement.setString(1, MODULE);
            try (ResultSet row = statement.executeQuery()) {
                return row.next() ? row.getInt(1) : 0;
            }
        } catch (SQLException missingTable) {
            return 0;
        }
    }

    private static void writeVersion(Connection connection, int version) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "INSERT INTO " + VERSIONS_TABLE + " (module, version) VALUES (?, ?)"
                        + " ON CONFLICT(module) DO UPDATE SET version = excluded.version")) {
            statement.setString(1, MODULE);
            statement.setInt(2, version);
            statement.executeUpdate();
        }
    }
}
