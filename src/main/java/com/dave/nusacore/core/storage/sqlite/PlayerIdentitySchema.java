package com.dave.nusacore.core.storage.sqlite;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;

/**
 * The NusaID schema: a stable identity per player that is not a Mojang (or offline) UUID.
 *
 * <p>Why this exists. The server runs {@code online-mode=false}, so a player's UUID is derived from their
 * <em>username</em>. A player who renames therefore arrives as a different identity, and the old wallet, claims and
 * guild membership become unreachable. NusaID is the name the server remembers, keyed by the UUID the network knows,
 * so a rename moves the name rather than the identity.
 *
 * <p>Why it lives in the economy database. It is the only database every module already opens, and the identity is
 * what the ledger, the wallet and the tax payer all refer to. It is <em>not</em> a foreign key from those tables yet:
 * see {@code docs/nusaid.md} for why a column migration is a separate decision.
 *
 * <p>Nothing here replaces a UUID in a game-facing path. {@code player.getUUID()} still keys the world, and every
 * module still stores {@code *_uuid}. NusaID is a translation table, and its one rule is that a UUID may have at most
 * one active NusaID while a NusaID may gather several UUIDs over time.
 */
public final class PlayerIdentitySchema {
    /** The version this build writes and expects. Bump it only together with a new migration below. */
    public static final int CURRENT_VERSION = 1;

    /** Module name recorded in {@code nusacore_schema}. */
    public static final String MODULE = "identity";

    /** Stands in for the UUID column on a link whose UUID is not known yet. */
    public static final String UNKNOWN_UUID = "unknown";

    private static final String VERSIONS_TABLE = "nusacore_schema";

    private static final List<List<String>> MIGRATIONS = List.of(
            // Version 1: the identity itself, the names it has used, and the links a UUID may have had.
            List.of(
                    """
                    CREATE TABLE player_identity (
                        nusaid      TEXT PRIMARY KEY CHECK (length(nusaid) BETWEEN 9 AND 16),
                        display_name TEXT NOT NULL CHECK (length(display_name) BETWEEN 1 AND 32),
                        first_seen  TEXT NOT NULL,
                        last_seen   TEXT NOT NULL,
                        revoked_at  TEXT
                    )
                    """,
                    """
                    CREATE TABLE player_identity_names (
                        nusaid     TEXT NOT NULL REFERENCES player_identity (nusaid) ON DELETE CASCADE,
                        name_key   TEXT NOT NULL CHECK (length(name_key) BETWEEN 1 AND 32),
                        first_seen TEXT NOT NULL,
                        last_seen  TEXT NOT NULL,
                        PRIMARY KEY (nusaid, name_key)
                    )
                    """,
                    """
                    CREATE TABLE player_identity_links (
                        nusaid      TEXT NOT NULL REFERENCES player_identity (nusaid) ON DELETE CASCADE,
                        player_uuid TEXT NOT NULL CHECK (length(player_uuid) BETWEEN 1 AND 36),
                        linked_at   TEXT NOT NULL,
                        last_seen   TEXT NOT NULL,
                        PRIMARY KEY (nusaid, player_uuid)
                    )
                    """,
                    // A UUID belongs to exactly one identity at a time. This is a plain UNIQUE rather than a partial
                    // index on purpose: SQLite partial indexes cannot look at another table's revoked_at column, and
                    // a rule that is only enforced in Java is a rule that gets skipped. Revoking therefore *moves*
                    // the link (the service deletes the row and re-links), which keeps this constraint true and makes
                    // the move visible in the same transaction.
                    """
                    CREATE UNIQUE INDEX player_identity_links_uuid ON player_identity_links (player_uuid)
                    """,
                    "CREATE INDEX player_identity_names_name ON player_identity_names (name_key)",
                    "CREATE INDEX player_identity_names_last ON player_identity_names (last_seen)"));

    private PlayerIdentitySchema() {
    }

    /** The statements for one target version, for tests and for {@link #apply}. */
    public static List<String> migration(int targetVersion) {
        if (targetVersion < 1 || targetVersion > CURRENT_VERSION) {
            throw new IllegalArgumentException("no identity migration to version " + targetVersion);
        }
        return MIGRATIONS.get(targetVersion - 1);
    }

    /**
     * Brings the identity tables up to {@link #CURRENT_VERSION}.
     *
     * <p>{@link CurrencySchema} is applied first because this schema shares its file and its version table. The
     * version is read inside the write transaction, not before it: on a new world every economy module opens this file
     * at once, and a read outside the lock would let two of them both see version 0.
     *
     * @throws SQLException when the database cannot be read or written, or the identity version is newer than this
     *     build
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
                throw new SQLException("identity database schema version " + version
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

    /** The identity schema version recorded in this database, or 0 when the module has never been applied. */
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
