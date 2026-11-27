package com.dave.nusacore.core.storage.sqlite;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;

/**
 * The guild schema, versioned and applied in order, inside the economy database.
 *
 * <p>It shares a file with the wallet and ledger, so it cannot use {@code PRAGMA user_version}: that header belongs to
 * {@link CurrencySchema}. Instead each module records its own version in {@code nusacore_schema}, which lets both
 * schemas grow independently without one rewriting the other's version.
 *
 * <p>The constraints mirror the domain, so the database refuses a row the code could not read:
 * <ul>
 *   <li>{@code guild_members} has a unique index on {@code player_uuid}, which is GQ-018 (one guild per player)
 *       enforced where it cannot be bypassed.</li>
 *   <li>A partial unique index allows exactly one {@code OWNER} row per guild.</li>
 *   <li>{@code purchase_price} is an integer, never negative, and stored on the guild so a refund uses the price that
 *       was actually charged (GQ-025).</li>
 *   <li>A member or invite row is deleted with its guild.</li>
 * </ul>
 */
public final class GuildSchema {
    /** The version this build writes and expects. Bump it only together with a new migration below. */
    public static final int CURRENT_VERSION = 1;

    /** Module name recorded in {@code nusacore_schema}. */
    public static final String MODULE = "guild";

    private static final String VERSIONS_TABLE = "nusacore_schema";

    private static final List<List<String>> MIGRATIONS = List.of(
            // Version 1: guilds, members, and pending invites.
            List.of(
                    """
                    CREATE TABLE guilds (
                        id                    TEXT PRIMARY KEY CHECK (length(id) = 36),
                        name                  TEXT NOT NULL CHECK (length(name) BETWEEN 3 AND 24),
                        name_key              TEXT NOT NULL UNIQUE CHECK (length(name_key) BETWEEN 3 AND 24),
                        description           TEXT NOT NULL DEFAULT '' CHECK (length(description) <= 120),
                        purchase_price        INTEGER NOT NULL
                                              CHECK (typeof(purchase_price) = 'integer' AND purchase_price >= 0),
                        purchase_operation_id TEXT NOT NULL CHECK (length(purchase_operation_id) = 36),
                        created_at            TEXT NOT NULL
                    )
                    """,
                    """
                    CREATE TABLE guild_members (
                        guild_id    TEXT NOT NULL REFERENCES guilds (id) ON DELETE CASCADE,
                        player_uuid TEXT NOT NULL CHECK (length(player_uuid) = 36),
                        role        TEXT NOT NULL CHECK (role IN ('OWNER', 'MEMBER')),
                        joined_at   TEXT NOT NULL,
                        PRIMARY KEY (guild_id, player_uuid)
                    )
                    """,
                    // GQ-018: one guild per player, enforced by the database rather than by a code path.
                    "CREATE UNIQUE INDEX guild_members_player ON guild_members (player_uuid)",
                    "CREATE UNIQUE INDEX guild_members_owner ON guild_members (guild_id) WHERE role = 'OWNER'",
                    """
                    CREATE TABLE guild_invites (
                        guild_id    TEXT NOT NULL REFERENCES guilds (id) ON DELETE CASCADE,
                        player_uuid TEXT NOT NULL CHECK (length(player_uuid) = 36),
                        invited_at  TEXT NOT NULL,
                        PRIMARY KEY (guild_id, player_uuid)
                    )
                    """));

    private GuildSchema() {
    }

    /** The statements for one target version, for tests and for {@link #apply}. */
    public static List<String> migration(int targetVersion) {
        if (targetVersion < 1 || targetVersion > CURRENT_VERSION) {
            throw new IllegalArgumentException("no guild migration to version " + targetVersion);
        }
        return MIGRATIONS.get(targetVersion - 1);
    }

    /**
     * Brings the guild tables up to {@link #CURRENT_VERSION}.
     *
     * <p>{@link CurrencySchema} is applied first, because a paid creation writes the wallet and the ledger in the same
     * transaction as the guild row. Both schemas are idempotent, so opening in either order is safe.
     *
     * @throws SQLException when the database cannot be read or written, or the guild version is newer than this build
     */
    public static void apply(Connection connection) throws SQLException {
        CurrencySchema.apply(connection);
        // The transaction opens before the module version is read, for the same reason CurrencySchema does: on an
        // empty database every economy module opens this file at once, and a read outside the write lock would let
        // two of them both see version 0 and run the same CREATE TABLE. BEGIN IMMEDIATE serialises them.
        boolean autoCommit = connection.getAutoCommit();
        connection.setAutoCommit(false);
        try {
            try (Statement statement = connection.createStatement()) {
                statement.execute("CREATE TABLE IF NOT EXISTS " + VERSIONS_TABLE
                        + " (module TEXT PRIMARY KEY, version INTEGER NOT NULL)");
            }
            int version = readVersion(connection);
            if (version > CURRENT_VERSION) {
                throw new SQLException("guild database schema version " + version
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

    /** The guild schema version recorded in this database, or 0 when the module has never been applied. */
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
