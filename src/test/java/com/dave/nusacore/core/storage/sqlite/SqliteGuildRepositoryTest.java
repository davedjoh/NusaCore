package com.dave.nusacore.core.storage.sqlite;

import com.dave.nusacore.core.currency.CurrencyReason;
import com.dave.nusacore.core.currency.CurrencyRepository;
import com.dave.nusacore.core.guild.Guild;
import com.dave.nusacore.core.guild.GuildConfig;
import com.dave.nusacore.core.guild.GuildRepository;
import com.dave.nusacore.core.guild.GuildRequest;
import com.dave.nusacore.core.guild.GuildResult;
import com.dave.nusacore.core.guild.GuildRole;
import com.dave.nusacore.core.guild.GuildState;
import com.dave.nusacore.core.storage.StorageResult;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.sqlite.SQLiteDataSource;

import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.OptionalInt;
import java.util.OptionalLong;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The guild repository against a real SQLite file, in the same database as the Scrip wallet.
 *
 * <p>These tests are the evidence for the one claim the design rests on: a paid guild action debits the wallet, writes
 * one ledger row, and changes the guild rows in a single transaction, so a failure leaves no half-state and a refund
 * uses the price that was recorded.
 */
class SqliteGuildRepositoryTest {
    private static final UUID OWNER = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final UUID MEMBER = UUID.fromString("22222222-2222-2222-2222-222222222222");
    private static final UUID THIRD = UUID.fromString("33333333-3333-3333-3333-333333333333");
    private static final Instant NOW = Instant.parse("2026-05-06T07:08:09Z");
    private static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);

    private static final GuildConfig CONFIG = new GuildConfig(
            OptionalLong.of(500), OptionalLong.of(100), OptionalLong.of(50), OptionalInt.of(50), OptionalInt.of(4));

    @TempDir
    Path temp;

    private final List<AutoCloseable> opened = new ArrayList<>();

    @Test
    void creationChargesTheWalletWritesOneLedgerRowAndStoresTheGuild() throws Exception {
        Path database = temp.resolve("economy.db");
        grant(database, OWNER, 1_000);
        SqliteGuildRepository repository = open(database);

        GuildResult result = create(repository, OWNER, "Nusa", UUID.randomUUID(), UUID.randomUUID());

        assertEquals(GuildResult.Status.CREATED, result.status());
        assertEquals(500, result.amount());
        assertEquals(500, balance(database, OWNER));
        List<String> ledger = ledger(database);
        assertEquals(1, ledger.size(), "one purchase, one ledger row");
        assertTrue(ledger.get(0).startsWith("GUILD_PURCHASE"), ledger.get(0));
        assertEquals(1, count(database, "SELECT COUNT(*) FROM guilds"));
        assertEquals(1, count(database, "SELECT COUNT(*) FROM guild_members"));
        assertEquals("OWNER", memberRole(database, OWNER));
    }

    @Test
    void anUnaffordableGuildLeavesNoGuildNoLedgerRowAndNoDebit() throws Exception {
        Path database = temp.resolve("economy.db");
        grant(database, OWNER, 100);
        SqliteGuildRepository repository = open(database);

        GuildResult result = create(repository, OWNER, "Nusa", UUID.randomUUID(), UUID.randomUUID());

        assertEquals(GuildResult.Status.INSUFFICIENT_FUNDS, result.status());
        assertEquals(500, result.amount());
        assertEquals(100, balance(database, OWNER));
        assertTrue(ledger(database).isEmpty());
        assertEquals(0, count(database, "SELECT COUNT(*) FROM guilds"));
    }

    @Test
    void theDatabaseItselfRefusesAPlayerInTwoGuilds() throws Exception {
        Path database = temp.resolve("economy.db");
        grant(database, OWNER, 1_000);
        SqliteGuildRepository repository = open(database);
        create(repository, OWNER, "First", UUID.randomUUID(), UUID.randomUUID());

        // GQ-018 has to hold even if a future code path forgets to check it, so the unique index is the last word.
        SQLException failure = assertThrows(SQLException.class, () -> {
            try (Connection connection = source(database).getConnection();
                    PreparedStatement statement = connection.prepareStatement(
                            "INSERT INTO guilds (id, name, name_key, description, purchase_price,"
                                    + " purchase_operation_id, created_at) VALUES (?, ?, ?, '', 0, ?, ?)")) {
                statement.setString(1, UUID.randomUUID().toString());
                statement.setString(2, "Second");
                statement.setString(3, "second");
                statement.setString(4, UUID.randomUUID().toString());
                statement.setString(5, NOW.toString());
                statement.executeUpdate();
                try (PreparedStatement member = connection.prepareStatement(
                        "INSERT INTO guild_members (guild_id, player_uuid, role, joined_at)"
                                + " SELECT id, ?, 'OWNER', ? FROM guilds WHERE name_key = 'second'")) {
                    member.setString(1, OWNER.toString());
                    member.setString(2, NOW.toString());
                    member.executeUpdate();
                }
            }
        });
        assertTrue(failure.getMessage().toLowerCase().contains("unique"), failure.getMessage());
    }

    @Test
    void disbandRefundsTheRecordedShareAndRemovesTheGuildAndItsMembers() throws Exception {
        Path database = temp.resolve("economy.db");
        grant(database, OWNER, 1_000);
        SqliteGuildRepository repository = open(database);
        create(repository, OWNER, "Nusa", UUID.randomUUID(), UUID.randomUUID());

        GuildResult result = apply(repository, new GuildRequest.Disband(OWNER, UUID.randomUUID()));

        assertEquals(GuildResult.Status.DISBANDED, result.status());
        assertEquals(250, result.amount(), "50 percent of the recorded 500");
        assertEquals(750, balance(database, OWNER));
        assertEquals(0, count(database, "SELECT COUNT(*) FROM guilds"));
        assertEquals(0, count(database, "SELECT COUNT(*) FROM guild_members"));
        assertTrue(ledger(database).stream().anyMatch(row -> row.startsWith("GUILD_REFUND")),
                "the refund is auditable: " + ledger(database));
    }

    @Test
    void renameAndDescribeChargeTheirOwnConfiguredPrice() throws Exception {
        Path database = temp.resolve("economy.db");
        grant(database, OWNER, 1_000);
        SqliteGuildRepository repository = open(database);
        create(repository, OWNER, "Nusa", UUID.randomUUID(), UUID.randomUUID());

        GuildResult renamed = apply(repository, new GuildRequest.Rename(OWNER, "NusaCore", UUID.randomUUID()));
        assertEquals(GuildResult.Status.RENAMED, renamed.status());
        assertEquals(100, renamed.amount());
        assertEquals(400, balance(database, OWNER));

        GuildResult described = apply(repository,
                new GuildRequest.Describe(OWNER, "Survival together", UUID.randomUUID()));
        assertEquals(GuildResult.Status.DESCRIPTION_CHANGED, described.status());
        assertEquals(50, described.amount());
        assertEquals(350, balance(database, OWNER));

        assertEquals(3, ledger(database).size(), "purchase, rename, describe");
        assertEquals("NusaCore", guildName(database));
        assertEquals("Survival together", guildDescription(database));
    }

    @Test
    void inviteAcceptLeaveKickAndTransferAllPersist() throws Exception {
        Path database = temp.resolve("economy.db");
        grant(database, OWNER, 1_000);
        SqliteGuildRepository repository = open(database);
        create(repository, OWNER, "Nusa", UUID.randomUUID(), UUID.randomUUID());

        assertEquals(GuildResult.Status.INVITED,
                apply(repository, new GuildRequest.Invite(OWNER, MEMBER)).status());
        assertEquals(1, count(database, "SELECT COUNT(*) FROM guild_invites"));

        GuildResult joined = apply(repository, new GuildRequest.Accept(MEMBER, guildId(database)));
        assertEquals(GuildResult.Status.JOINED, joined.status());
        assertEquals(2, count(database, "SELECT COUNT(*) FROM guild_members"));
        assertEquals(0, count(database, "SELECT COUNT(*) FROM guild_invites"), "joining clears the invite");

        GuildResult transferred = apply(repository, new GuildRequest.Transfer(OWNER, MEMBER));
        assertEquals(GuildResult.Status.OWNERSHIP_TRANSFERRED, transferred.status());
        assertEquals("OWNER", memberRole(database, MEMBER));
        assertEquals("MEMBER", memberRole(database, OWNER));

        // The new owner may kick, and after that they are the only member, so leaving is refused to an owner.
        assertEquals(GuildResult.Status.KICKED,
                apply(repository, new GuildRequest.Kick(MEMBER, OWNER)).status());
        assertEquals(1, count(database, "SELECT COUNT(*) FROM guild_members"));
        assertEquals(GuildResult.Status.OWNER_CANNOT_LEAVE,
                apply(repository, new GuildRequest.Leave(MEMBER)).status());

        // A plain member may leave.
        apply(repository, new GuildRequest.Invite(MEMBER, THIRD));
        apply(repository, new GuildRequest.Accept(THIRD, guildId(database)));
        assertEquals(GuildResult.Status.LEFT, apply(repository, new GuildRequest.Leave(THIRD)).status());
        assertEquals(1, count(database, "SELECT COUNT(*) FROM guild_members"));
    }

    @Test
    void theMemberCapIsEnforcedInsideTheTransaction() throws Exception {
        Path database = temp.resolve("economy.db");
        grant(database, OWNER, 1_000);
        GuildConfig twoSeats = new GuildConfig(OptionalLong.of(500), OptionalLong.of(100), OptionalLong.of(50),
                OptionalInt.of(50), OptionalInt.of(2));
        SqliteGuildRepository repository = open(database, twoSeats);
        create(repository, OWNER, "Nusa", UUID.randomUUID(), UUID.randomUUID());
        apply(repository, new GuildRequest.Invite(OWNER, MEMBER));
        apply(repository, new GuildRequest.Accept(MEMBER, guildId(database)));

        GuildResult refused = apply(repository, new GuildRequest.Invite(OWNER, THIRD));
        assertEquals(GuildResult.Status.GUILD_FULL, refused.status());
        assertEquals(2, refused.amount());
        assertEquals(0, count(database, "SELECT COUNT(*) FROM guild_invites"));
    }

    @Test
    void aReplayedOperationIdIsRefusedInsteadOfChargingTwice() throws Exception {
        Path database = temp.resolve("economy.db");
        grant(database, OWNER, 1_000);
        SqliteGuildRepository repository = open(database);
        UUID operation = UUID.randomUUID();
        create(repository, OWNER, "Nusa", UUID.randomUUID(), operation);

        GuildResult replay = create(repository, OWNER, "Nusa", UUID.randomUUID(), operation);

        assertEquals(GuildResult.Status.ALREADY_APPLIED, replay.status());
        assertEquals(500, balance(database, OWNER), "a replay must not charge again");
        assertEquals(1, ledger(database).size());
    }

    @Test
    void stateAndRolesSurviveACloseAndReopen() throws Exception {
        Path database = temp.resolve("economy.db");
        grant(database, OWNER, 1_000);
        SqliteGuildRepository first = open(database);
        create(first, OWNER, "Nusa", UUID.randomUUID(), UUID.randomUUID());
        apply(first, new GuildRequest.Invite(OWNER, MEMBER));
        apply(first, new GuildRequest.Accept(MEMBER, guildId(database)));
        first.close();
        opened.remove(first);

        SqliteGuildRepository second = open(database);
        GuildRepository.GuildSnapshot snapshot = second.loadAll().join().valueOrNull();
        assertNotNull(snapshot);
        assertTrue(snapshot.complete());
        Guild guild = snapshot.state().guildOf(OWNER).orElseThrow();
        assertEquals("Nusa", guild.name());
        assertEquals(500, guild.purchasePrice());
        assertEquals(GuildRole.OWNER, guild.roleOf(OWNER).orElseThrow());
        assertEquals(GuildRole.MEMBER, guild.roleOf(MEMBER).orElseThrow());
        assertEquals(guild.id(), snapshot.state().guildOf(MEMBER).orElseThrow().id());
    }

    @Test
    void aGuildRowThatDisagreesWithItsOwnNameIsReportedInsteadOfGuessedAt() throws Exception {
        Path database = temp.resolve("economy.db");
        grant(database, OWNER, 1_000);
        SqliteGuildRepository repository = open(database);
        create(repository, OWNER, "Nusa", UUID.randomUUID(), UUID.randomUUID());

        try (Connection connection = source(database).getConnection();
                Statement statement = connection.createStatement()) {
            statement.executeUpdate("UPDATE guilds SET name_key = 'notthesame'");
        }

        GuildRepository.GuildSnapshot snapshot = repository.loadAll().join().valueOrNull();
        assertNotNull(snapshot);
        assertFalse(snapshot.complete(), "a row the domain refuses must be reported, not silently dropped");
        assertFalse(snapshot.unreadableRows().isEmpty());
    }

    @Test
    void theGuildSchemaSharesTheEconomyFileWithoutTouchingTheCurrencyVersion() throws Exception {
        Path database = temp.resolve("economy.db");
        SqliteCurrencyRepository currency = SqliteCurrencyRepository.open(database,
                Executors.newSingleThreadExecutor());
        opened.add(currency);
        assertTrue(currency.apply(new com.dave.nusacore.core.currency.CurrencyMutation(UUID.randomUUID(), OWNER, 900,
                CurrencyReason.ADMIN_GRANT, null, NOW)).join().ok());
        currency.close();
        opened.remove(currency);

        SqliteGuildRepository guilds = open(database);
        create(guilds, OWNER, "Nusa", UUID.randomUUID(), UUID.randomUUID());

        try (Connection connection = source(database).getConnection()) {
            assertEquals(CurrencySchema.CURRENT_VERSION, CurrencySchema.readVersion(connection),
                "the wallet schema version is untouched");
            assertEquals(GuildSchema.CURRENT_VERSION, GuildSchema.readVersion(connection));
        }
        assertEquals(400, balance(database, OWNER), "900 granted, 500 spent");
    }

    // ---------------------------------------------------------------------------------------------------------

    private SqliteGuildRepository open(Path database) throws SQLException {
        return open(database, CONFIG);
    }

    private SqliteGuildRepository open(Path database, GuildConfig config) throws SQLException {
        SqliteGuildRepository repository = SqliteGuildRepository.open(database, config, CLOCK,
                Executors.newSingleThreadExecutor());
        opened.add(repository);
        StorageResult<GuildRepository.GuildSnapshot> loaded = repository.loadAll().join();
        assertTrue(loaded.ok(), loaded.detail());
        return repository;
    }

    private static GuildResult create(SqliteGuildRepository repository, UUID actor, String name, UUID guildId,
            UUID operation) {
        return apply(repository, new GuildRequest.Create(actor, name, guildId, operation));
    }

    private static GuildResult apply(SqliteGuildRepository repository, GuildRequest request) {
        StorageResult<GuildRepository.GuildApplyResult> result = repository.apply(request).join();
        assertTrue(result.ok(), result.detail());
        return result.valueOrNull().result();
    }

    /** Gives a player Scrip the same way the server does, through the real wallet repository. */
    private void grant(Path database, UUID player, long amount) throws SQLException {
        SqliteCurrencyRepository currency = SqliteCurrencyRepository.open(database,
                Executors.newSingleThreadExecutor());
        try {
            assertTrue(currency.loadAll().join().ok());
            StorageResult<?> applied = currency.apply(new com.dave.nusacore.core.currency.CurrencyMutation(
                    UUID.randomUUID(), player, amount, CurrencyReason.ADMIN_GRANT, null, NOW)).join();
            assertTrue(applied.ok(), applied.detail());
        } finally {
            currency.close();
        }
    }

    private static SQLiteDataSource source(Path database) {
        return SqliteDataSourceFactory.create(database);
    }

    private static long balance(Path database, UUID player) throws SQLException {
        try (Connection connection = source(database).getConnection();
                PreparedStatement statement = connection.prepareStatement(
                        "SELECT balance FROM currency_wallets WHERE player_uuid = ?")) {
            statement.setString(1, player.toString());
            try (ResultSet row = statement.executeQuery()) {
                return row.next() ? row.getLong(1) : 0L;
            }
        }
    }

    private static List<String> ledger(Path database) throws SQLException {
        List<String> rows = new ArrayList<>();
        try (Connection connection = source(database).getConnection();
                Statement statement = connection.createStatement();
                ResultSet result = statement.executeQuery(
                        "SELECT reason, delta FROM currency_transactions WHERE reason LIKE 'GUILD%' ORDER BY id")) {
            while (result.next()) {
                rows.add(result.getString(1) + " " + result.getLong(2));
            }
        }
        return rows;
    }

    private static int count(Path database, String sql) throws SQLException {
        try (Connection connection = source(database).getConnection();
                Statement statement = connection.createStatement();
                ResultSet result = statement.executeQuery(sql)) {
            return result.next() ? result.getInt(1) : -1;
        }
    }

    private static String memberRole(Path database, UUID player) throws SQLException {
        try (Connection connection = source(database).getConnection();
                PreparedStatement statement = connection.prepareStatement(
                        "SELECT role FROM guild_members WHERE player_uuid = ?")) {
            statement.setString(1, player.toString());
            try (ResultSet row = statement.executeQuery()) {
                return row.next() ? row.getString(1) : null;
            }
        }
    }

    private static UUID guildId(Path database) throws SQLException {
        try (Connection connection = source(database).getConnection();
                Statement statement = connection.createStatement();
                ResultSet row = statement.executeQuery("SELECT id FROM guilds")) {
            assertTrue(row.next());
            return UUID.fromString(row.getString(1));
        }
    }

    private static String guildName(Path database) throws SQLException {
        try (Connection connection = source(database).getConnection();
                Statement statement = connection.createStatement();
                ResultSet row = statement.executeQuery("SELECT name FROM guilds")) {
            assertTrue(row.next());
            return row.getString(1);
        }
    }

    private static String guildDescription(Path database) throws SQLException {
        try (Connection connection = source(database).getConnection();
                Statement statement = connection.createStatement();
                ResultSet row = statement.executeQuery("SELECT description FROM guilds")) {
            assertTrue(row.next());
            return row.getString(1);
        }
    }

    @org.junit.jupiter.api.BeforeAll
    static void bootstrap() {
        net.minecraft.SharedConstants.tryDetectVersion();
        net.minecraft.server.Bootstrap.bootStrap();
    }

    @org.junit.jupiter.api.AfterEach
    void closeEverything() {
        for (AutoCloseable closeable : opened) {
            try {
                closeable.close();
            } catch (Exception ignored) {
                // A test failure is reported by its assertion, not by a close in teardown.
            }
        }
        opened.clear();
    }
}
