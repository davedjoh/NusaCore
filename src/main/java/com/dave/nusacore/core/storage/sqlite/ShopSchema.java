package com.dave.nusacore.core.storage.sqlite;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;

/**
 * The shop schema, versioned per module inside the economy database.
 *
 * <p>It lives beside the wallet and ledger for the same reason the tax tables do: paying a seller is one transaction
 * that credits a wallet, writes a ledger row, and records the price the seller now carries. Splitting the price into
 * another file would let a crash credit the Scrip without lowering the price, which is exactly the arbitrage GQ-064
 * exists to prevent.
 *
 * <p>One row per (player, item), because the penalty is per seller and per item and nothing else (GQ-064). The
 * constraints mirror that: the pair is the primary key, the penalty is a bounded integer, and the item is a registry
 * id rather than a display name.
 */
public final class ShopSchema {
    /** The version this build writes and expects. Bump it only together with a new migration below. */
    public static final int CURRENT_VERSION = 1;

    /** Module name recorded in {@code nusacore_schema}. */
    public static final String MODULE = "shop";

    private static final String VERSIONS_TABLE = "nusacore_schema";

    private static final List<List<String>> MIGRATIONS = List.of(
            // Version 1: the per-seller, per-item price penalty (GQ-064, GQ-070, GQ-074).
            List.of(
                    """
                    CREATE TABLE shop_price_state (
                        player_uuid     TEXT NOT NULL CHECK (length(player_uuid) = 36),
                        item_id         TEXT NOT NULL CHECK (length(item_id) BETWEEN 3 AND 96),
                        penalty_percent INTEGER NOT NULL
                                        CHECK (typeof(penalty_percent) = 'integer'
                                               AND penalty_percent BETWEEN 0 AND 60),
                        updated_at      TEXT NOT NULL,
                        PRIMARY KEY (player_uuid, item_id)
                    )
                    """,
                    "CREATE INDEX shop_price_state_updated ON shop_price_state (updated_at)"));

    private ShopSchema() {
    }

    /** The statements for one target version, for tests and for {@link #apply}. */
    public static List<String> migration(int targetVersion) {
        if (targetVersion < 1 || targetVersion > CURRENT_VERSION) {
            throw new IllegalArgumentException("no shop migration to version " + targetVersion);
        }
        return MIGRATIONS.get(targetVersion - 1);
    }

    /**
     * Brings the shop tables up to {@link #CURRENT_VERSION}.
     *
     * <p>{@link CurrencySchema} is applied first, because a sale writes the wallet and the ledger in the same
     * transaction as the price row. Both schemas are idempotent, so opening in either order is safe.
     *
     * <p>The version is read inside the write transaction, not before it. On a new world every economy module opens
     * this file at once; a read outside the lock lets two of them both see version 0 and run the same
     * {@code CREATE TABLE}, and the loser goes offline for the session.
     *
     * @throws SQLException when the database cannot be read or written, or the shop version is newer than this build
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
                throw new SQLException("shop database schema version " + version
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

    /** The shop schema version recorded in this database, or 0 when the module has never been applied. */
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
