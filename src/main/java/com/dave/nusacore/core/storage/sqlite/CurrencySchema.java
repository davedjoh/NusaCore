package com.dave.nusacore.core.storage.sqlite;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;

/** Versioned schema for the Scrip wallet and transaction ledger. */
public final class CurrencySchema {
    public static final int CURRENT_VERSION = 2;

    private static final List<List<String>> MIGRATIONS = List.of(List.of(
            """
            CREATE TABLE currency_wallets (
                player_uuid TEXT PRIMARY KEY CHECK (length(player_uuid) = 36),
                balance INTEGER NOT NULL CHECK (typeof(balance) = 'integer' AND balance >= 0)
            )
            """,
            """
            CREATE TABLE currency_transactions (
                id             INTEGER PRIMARY KEY AUTOINCREMENT,
                operation_id   TEXT NOT NULL UNIQUE CHECK (length(operation_id) = 36),
                player_uuid    TEXT NOT NULL CHECK (length(player_uuid) = 36),
                delta          INTEGER NOT NULL CHECK (typeof(delta) = 'integer' AND delta <> 0),
                balance_before INTEGER NOT NULL CHECK (typeof(balance_before) = 'integer'
                                                       AND balance_before >= 0),
                balance_after  INTEGER NOT NULL CHECK (typeof(balance_after) = 'integer' AND balance_after >= 0),
                reason         TEXT NOT NULL CHECK (length(reason) BETWEEN 1 AND 64),
                reference      TEXT CHECK (reference IS NULL OR length(reference) <= 128),
                occurred_at    TEXT NOT NULL
            )
            """,
            "CREATE INDEX currency_transactions_player ON currency_transactions (player_uuid, id)",
            "CREATE INDEX currency_transactions_time ON currency_transactions (occurred_at)"),
            // 2: one row per player per local day, written when they leave. The daily picture of progress, kept apart
            // from the ledger so a report never has to replay every transaction.
            List.of(
                    """
                    CREATE TABLE currency_player_days (
                        day         TEXT NOT NULL CHECK (length(day) = 10),
                        player_uuid TEXT NOT NULL CHECK (length(player_uuid) = 36),
                        balance     INTEGER NOT NULL CHECK (typeof(balance) = 'integer' AND balance >= 0),
                        play_ticks  INTEGER NOT NULL CHECK (typeof(play_ticks) = 'integer' AND play_ticks >= 0),
                        PRIMARY KEY (day, player_uuid)
                    )
                    """,
                    "CREATE INDEX currency_player_days_player ON currency_player_days (player_uuid, day)"));

    private CurrencySchema() { }

    public static List<String> migration(int targetVersion) {
        if (targetVersion < 1 || targetVersion > CURRENT_VERSION) {
            throw new IllegalArgumentException("no currency migration to version " + targetVersion);
        }
        return MIGRATIONS.get(targetVersion - 1);
    }

    public static void apply(Connection connection) throws SQLException {
        // The transaction is opened before the version is read, not after. On an empty database every module opens
        // the same file at once, and a read outside the lock lets two of them both see version 0 and then both run
        // the same CREATE TABLE. BEGIN IMMEDIATE takes the write lock, so the second reader waits and sees the
        // first one's committed version.
        boolean autoCommit = connection.getAutoCommit();
        connection.setAutoCommit(false);
        try {
            int version = readVersion(connection);
            if (version > CURRENT_VERSION) {
                throw new SQLException("currency database schema version " + version
                        + " is newer than this build supports (" + CURRENT_VERSION + ")");
            }
            if (version < CURRENT_VERSION) {
                for (int target = version + 1; target <= CURRENT_VERSION; target++) {
                    try (Statement statement = connection.createStatement()) {
                        for (String sql : migration(target)) statement.execute(sql);
                    }
                }
                try (Statement statement = connection.createStatement()) {
                    statement.execute("PRAGMA user_version = " + CURRENT_VERSION);
                }
            }
            connection.commit();
        } catch (SQLException failure) {
            connection.rollback();
            throw failure;
        } finally {
            connection.setAutoCommit(autoCommit);
        }
    }

    public static int readVersion(Connection connection) throws SQLException {
        try (Statement statement = connection.createStatement();
                ResultSet result = statement.executeQuery("PRAGMA user_version")) {
            if (!result.next()) throw new SQLException("could not read currency schema version");
            return result.getInt(1);
        }
    }
}
