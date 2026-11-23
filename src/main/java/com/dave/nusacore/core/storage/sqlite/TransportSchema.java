package com.dave.nusacore.core.storage.sqlite;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;

/**
 * The transport schema, versioned and applied in order, inside the economy database.
 *
 * <p>Licences live with the wallet for the same reason guilds do: buying one debits a wallet and writes a ledger row,
 * and those must commit together (GQ-026). The animals themselves are Minecraft entities and are not stored here; only
 * the ownership claim is.
 *
 * <p>The version is recorded per module in {@code nusacore_schema}, so the wallet's {@code PRAGMA user_version} is
 * untouched and each module can grow on its own.
 *
 * <p>The constraints mirror the domain:
 * <ul>
 *   <li>one row per entity, so an animal cannot have two owners.</li>
 *   <li>{@code operation_id} is unique, so a retried purchase cannot insert a second licence for one payment.</li>
 * </ul>
 */
public final class TransportSchema {
    /** The version this build writes and expects. Bump it only together with a new migration below. */
    public static final int CURRENT_VERSION = 1;

    /** Module name recorded in {@code nusacore_schema}. */
    public static final String MODULE = "transport";

    private static final String VERSIONS_TABLE = "nusacore_schema";

    private static final List<List<String>> MIGRATIONS = List.of(
            // Version 1: one row per registered animal.
            List.of(
                    """
                    CREATE TABLE transport_registrations (
                        entity_id     TEXT PRIMARY KEY CHECK (length(entity_id) = 36),
                        owner_uuid    TEXT NOT NULL CHECK (length(owner_uuid) = 36),
                        entity_type   TEXT NOT NULL CHECK (length(entity_type) BETWEEN 1 AND 128),
                        registered_at TEXT NOT NULL,
                        operation_id  TEXT NOT NULL UNIQUE CHECK (length(operation_id) = 36)
                    )
                    """,
                    "CREATE INDEX transport_owner ON transport_registrations (owner_uuid)"));

    private TransportSchema() {
    }

    /** The statements for one target version, for tests and for {@link #apply}. */
    public static List<String> migration(int targetVersion) {
        if (targetVersion < 1 || targetVersion > CURRENT_VERSION) {
            throw new IllegalArgumentException("no transport migration to version " + targetVersion);
        }
        return MIGRATIONS.get(targetVersion - 1);
    }

    /**
     * Brings the transport tables up to {@link #CURRENT_VERSION}.
     *
     * <p>The currency schema is applied first because buying a licence writes the wallet and the ledger in the same
     * transaction as the registration row. Both schemas are idempotent, so opening in either order is safe.
     */
    public static void apply(Connection connection) throws SQLException {
        CurrencySchema.apply(connection);
        try (Statement statement = connection.createStatement()) {
            statement.execute("CREATE TABLE IF NOT EXISTS " + VERSIONS_TABLE
                    + " (module TEXT PRIMARY KEY, version INTEGER NOT NULL)");
        }
        int version = readVersion(connection);
        if (version > CURRENT_VERSION) {
            throw new SQLException("transport database schema version " + version
                    + " is newer than this build supports (" + CURRENT_VERSION + ")");
        }
        if (version == CURRENT_VERSION) {
            return;
        }

        boolean autoCommit = connection.getAutoCommit();
        connection.setAutoCommit(false);
        try {
            for (int target = version + 1; target <= CURRENT_VERSION; target++) {
                try (Statement statement = connection.createStatement()) {
                    for (String sql : migration(target)) {
                        statement.execute(sql);
                    }
                }
            }
            writeVersion(connection, CURRENT_VERSION);
            connection.commit();
        } catch (SQLException failure) {
            connection.rollback();
            throw failure;
        } finally {
            connection.setAutoCommit(autoCommit);
        }
    }

    /** The transport schema version recorded in this database, or 0 when the module has never been applied. */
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
