package com.dave.nusacore.core.storage.sqlite;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;

/**
 * The quest schema, versioned and applied in order, inside the economy database.
 *
 * <p>Quests live with the wallet and the guild tables for the same reason guilds do: a completion pays Scrip, adds GP,
 * and records progress, and those must commit together (GQ-006, GQ-009, GQ-026). A separate file would need a
 * compensating refund for every failure between the writes.
 *
 * <p>The version is recorded per module in {@code nusacore_schema}, so the wallet's {@code PRAGMA user_version} is
 * untouched and each module can grow on its own.
 *
 * <p>The constraints mirror the domain:
 * <ul>
 *   <li>{@code scope} is {@code PERSONAL} or {@code GUILD}.</li>
 *   <li>a guild quest row must carry a positive {@code reward_points}, which is the GP of GQ-009.</li>
 *   <li>progress is unique per quest, owner, and cycle, so one owner cannot accumulate two rows for the same quest.</li>
 *   <li>a contribution is unique per quest, guild, and player, which is the grain GQ-030 divides by.</li>
 *   <li>a reward item row is either undelivered ({@code delivered_at} is null) or delivered, never partially.</li>
 * </ul>
 */
public final class QuestSchema {
    /** The version this build writes and expects. Bump it only together with a new migration below. */
    public static final int CURRENT_VERSION = 3;

    /** Module name recorded in {@code nusacore_schema}. */
    public static final String MODULE = "quest";

    private static final String VERSIONS_TABLE = "nusacore_schema";

    private static final List<List<String>> MIGRATIONS = List.of(
            // Version 1: definitions, progress, contributions, point balances, and pending item rewards.
            List.of(
                    """
                    CREATE TABLE quests (
                        id                TEXT PRIMARY KEY CHECK (length(id) = 36),
                        scope             TEXT NOT NULL CHECK (scope IN ('PERSONAL', 'GUILD')),
                        title             TEXT NOT NULL CHECK (length(title) BETWEEN 3 AND 48),
                        objective_kind    TEXT NOT NULL CHECK (objective_kind IN ('BLOCK_BREAK', 'ENTITY_KILL', 'ADMIN')),
                        objective_subject TEXT NOT NULL DEFAULT '' CHECK (length(objective_subject) <= 128),
                        target            INTEGER NOT NULL CHECK (typeof(target) = 'integer' AND target >= 1),
                        reward_points     INTEGER NOT NULL DEFAULT 0
                                          CHECK (typeof(reward_points) = 'integer' AND reward_points >= 0),
                        reward_scrip      INTEGER NOT NULL DEFAULT 0
                                          CHECK (typeof(reward_scrip) = 'integer' AND reward_scrip >= 0),
                        reward_items      TEXT NOT NULL DEFAULT '',
                        share_items       INTEGER NOT NULL DEFAULT 0 CHECK (share_items IN (0, 1)),
                        min_contribution  INTEGER NOT NULL DEFAULT 0
                                          CHECK (typeof(min_contribution) = 'integer' AND min_contribution >= 0),
                        active            INTEGER NOT NULL DEFAULT 1 CHECK (active IN (0, 1)),
                        created_at        TEXT NOT NULL,
                        CHECK (scope = 'PERSONAL' OR reward_points > 0)
                    )
                    """,
                    """
                    CREATE TABLE quest_progress (
                        quest_id     TEXT NOT NULL REFERENCES quests (id) ON DELETE CASCADE,
                        owner_id     TEXT NOT NULL CHECK (length(owner_id) = 36),
                        cycle        INTEGER NOT NULL DEFAULT 1 CHECK (cycle >= 1),
                        progress     INTEGER NOT NULL DEFAULT 0
                                     CHECK (typeof(progress) = 'integer' AND progress >= 0),
                        completed_at TEXT,
                        rewarded_at  TEXT,
                        PRIMARY KEY (quest_id, owner_id, cycle),
                        CHECK (completed_at IS NULL OR rewarded_at IS NULL OR rewarded_at >= completed_at)
                    )
                    """,
                    """
                    CREATE TABLE quest_contributions (
                        quest_id    TEXT NOT NULL REFERENCES quests (id) ON DELETE CASCADE,
                        guild_id    TEXT NOT NULL CHECK (length(guild_id) = 36),
                        player_uuid TEXT NOT NULL CHECK (length(player_uuid) = 36),
                        amount      INTEGER NOT NULL CHECK (typeof(amount) = 'integer' AND amount > 0),
                        PRIMARY KEY (quest_id, guild_id, player_uuid)
                    )
                    """,
                    """
                    CREATE TABLE quest_player_points (
                        player_uuid TEXT PRIMARY KEY CHECK (length(player_uuid) = 36),
                        points      INTEGER NOT NULL CHECK (typeof(points) = 'integer' AND points >= 0)
                    )
                    """,
                    """
                    CREATE TABLE quest_guild_points (
                        guild_id TEXT PRIMARY KEY CHECK (length(guild_id) = 36),
                        points   INTEGER NOT NULL CHECK (typeof(points) = 'integer' AND points >= 0)
                    )
                    """,
                    """
                    CREATE TABLE quest_reward_items (
                        id           INTEGER PRIMARY KEY AUTOINCREMENT,
                        quest_id     TEXT NOT NULL CHECK (length(quest_id) = 36),
                        player_uuid  TEXT NOT NULL CHECK (length(player_uuid) = 36),
                        item_id      TEXT NOT NULL CHECK (length(item_id) BETWEEN 3 AND 128),
                        count        INTEGER NOT NULL CHECK (typeof(count) = 'integer' AND count > 0),
                        awarded_at   TEXT NOT NULL,
                        delivered_at TEXT
                    )
                    """,
                    "CREATE INDEX quest_reward_items_pending ON quest_reward_items (player_uuid)"
                            + " WHERE delivered_at IS NULL"),
            // Version 2: a daily quest counts in the UTC day as its cycle, so one progress row per day.
            List.of(
                    "ALTER TABLE quests ADD COLUMN daily INTEGER NOT NULL DEFAULT 0 CHECK (daily IN (0, 1))"),
            // Version 3: a player contract is a quest row with a publisher, an escrow, and at most one taker.
            List.of(
                    "ALTER TABLE quests ADD COLUMN publisher_id TEXT"
                            + " CHECK (publisher_id IS NULL OR length(publisher_id) = 36)",
                    "ALTER TABLE quests ADD COLUMN escrow_scrip INTEGER NOT NULL DEFAULT 0"
                            + " CHECK (typeof(escrow_scrip) = 'integer' AND escrow_scrip >= 0)",
                    "ALTER TABLE quests ADD COLUMN taken_by TEXT CHECK (taken_by IS NULL OR length(taken_by) = 36)",
                    "CREATE INDEX quests_contract_board ON quests (taken_by) WHERE publisher_id IS NOT NULL"));

    private QuestSchema() {
    }

    /** The statements for one target version, for tests and for {@link #apply}. */
    public static List<String> migration(int targetVersion) {
        if (targetVersion < 1 || targetVersion > CURRENT_VERSION) {
            throw new IllegalArgumentException("no quest migration to version " + targetVersion);
        }
        return MIGRATIONS.get(targetVersion - 1);
    }

    /**
     * Brings the quest tables up to {@link #CURRENT_VERSION}.
     *
     * <p>The guild and currency schemas are applied first because a completion writes the wallet ledger and reads guild
     * membership. Every schema here is idempotent.
     *
     * <p>The version is read inside the write transaction, not before it. On a new world every economy module opens
     * this file at once; a read outside the lock lets two of them both see version 0 and run the same
     * {@code CREATE TABLE}, and the loser goes offline for the session.
     */
    public static void apply(Connection connection) throws SQLException {
        GuildSchema.apply(connection);
        boolean autoCommit = connection.getAutoCommit();
        connection.setAutoCommit(false);
        try {
            try (Statement statement = connection.createStatement()) {
                statement.execute("CREATE TABLE IF NOT EXISTS " + VERSIONS_TABLE
                        + " (module TEXT PRIMARY KEY, version INTEGER NOT NULL)");
            }
            int version = readVersion(connection);
            if (version > CURRENT_VERSION) {
                throw new SQLException("quest database schema version " + version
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

    /** The quest schema version recorded in this database, or 0 when the module has never been applied. */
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