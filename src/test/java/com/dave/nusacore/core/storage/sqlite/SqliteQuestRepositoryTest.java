package com.dave.nusacore.core.storage.sqlite;

import com.dave.nusacore.core.currency.CurrencyMutation;
import com.dave.nusacore.core.currency.CurrencyReason;
import com.dave.nusacore.core.quest.QuestDefinition;
import com.dave.nusacore.core.quest.QuestItemReward;
import com.dave.nusacore.core.quest.QuestObjective;
import com.dave.nusacore.core.quest.QuestObjectiveKind;
import com.dave.nusacore.core.quest.QuestRepository;
import com.dave.nusacore.core.quest.QuestRequest;
import com.dave.nusacore.core.quest.QuestResult;
import com.dave.nusacore.core.quest.QuestReward;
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
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The quest repository against a real SQLite file, in the same database as the Scrip wallet and the guilds.
 *
 * <p>These tests are the evidence for the claims the design rests on: progress only moves forward, a completion pays
 * exactly once even when the same signal is retried, a guild quest divides one fixed Scrip total by contribution
 * rather than paying each contributor the total, and the GP, the Scrip, the progress mark, and the queued item all
 * commit in one transaction.
 */
class SqliteQuestRepositoryTest {
    private static final UUID PLAYER = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final UUID SECOND = UUID.fromString("22222222-2222-2222-2222-222222222222");
    private static final UUID THIRD = UUID.fromString("33333333-3333-3333-3333-333333333333");
    private static final UUID GUILD = UUID.fromString("aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa");
    private static final Instant NOW = Instant.parse("2026-06-01T10:00:00Z");
    private static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);

    @TempDir
    Path temp;

    private final List<AutoCloseable> opened = new ArrayList<>();

    @Test
    void aPersonalQuestPaysScripOnceAndNeverPaysTwice() throws Exception {
        Path database = temp.resolve("economy.db");
        SqliteQuestRepository repository = open(database);
        UUID questId = UUID.randomUUID();
        assertResult(QuestResult.Status.DEFINED, apply(repository, createPersonal(questId, 3, 250, List.of())));

        assertEquals(QuestResult.Status.PROGRESSED, signal(repository, QuestObjectiveKind.BLOCK_BREAK, "minecraft:stone", 2).status());
        assertEquals(0, balance(database, PLAYER), "an incomplete quest pays nothing");

        QuestResult completed = signal(repository, QuestObjectiveKind.BLOCK_BREAK, "minecraft:stone", 1);
        assertEquals(QuestResult.Status.COMPLETED, completed.status());
        assertEquals(250, balance(database, PLAYER));
        assertEquals(1, ledgerCount(database, "QUEST_REWARD"), "one completion, one ledger row");

        QuestResult retried = signal(repository, QuestObjectiveKind.BLOCK_BREAK, "minecraft:stone", 1);
        assertEquals(QuestResult.Status.ALREADY_REWARDED, retried.status());
        assertEquals(250, balance(database, PLAYER), "a retried signal must not pay again");
        assertEquals(1, ledgerCount(database, "QUEST_REWARD"));
    }

    @Test
    void progressIsCappedAtTheTargetAndNeverMovesBackwards() throws Exception {
        Path database = temp.resolve("economy.db");
        SqliteQuestRepository repository = open(database);
        UUID questId = UUID.randomUUID();
        apply(repository, createPersonal(questId, 10, 1, List.of()));

        signal(repository, QuestObjectiveKind.BLOCK_BREAK, "minecraft:dirt", 4);
        assertEquals(4, progress(database, questId, PLAYER));

        // A retried signal with the same payload adds again; the MAX guard only stops a stale write from lowering it.
        signal(repository, QuestObjectiveKind.BLOCK_BREAK, "minecraft:dirt", 4);
        assertEquals(8, progress(database, questId, PLAYER));

        signal(repository, QuestObjectiveKind.BLOCK_BREAK, "minecraft:dirt", 50);
        assertEquals(10, progress(database, questId, PLAYER), "progress stops at the target");
    }

    @Test
    void aGuildQuestSplitsOneScripTotalByContributionAndPaysGpOnce() throws Exception {
        Path database = temp.resolve("economy.db");
        SqliteQuestRepository repository = open(database);
        seedGuild(database, GUILD, PLAYER, SECOND);

        UUID questId = UUID.randomUUID();
        QuestDefinition definition = new QuestDefinition(questId,
                com.dave.nusacore.core.quest.QuestScope.GUILD,
                "Raid the keep",
                new QuestObjective(QuestObjectiveKind.ENTITY_KILL, "minecraft:zombie"),
                10,
                QuestReward.guild(40, 300, List.of(), false),
                1,
                true,
                false,
                NOW);
        assertResult(QuestResult.Status.DEFINED, apply(repository, new QuestRequest.Create(PLAYER, definition)));

        // PLAYER contributes 3, SECOND contributes 1, THIRD is not in the guild.
        apply(repository, new QuestRequest.Signal(PLAYER, QuestObjectiveKind.ENTITY_KILL, "minecraft:zombie", 3));
        apply(repository, new QuestRequest.Signal(SECOND, QuestObjectiveKind.ENTITY_KILL, "minecraft:zombie", 1));

        QuestResult finished = apply(repository,
                new QuestRequest.Signal(PLAYER, QuestObjectiveKind.ENTITY_KILL, "minecraft:zombie", 6));
        assertEquals(QuestResult.Status.COMPLETED, finished.status());

        // PLAYER contributed 3 + 6 = 9, SECOND contributed 1, so 300 splits 270/30.
        assertEquals(270, balance(database, PLAYER));
        assertEquals(30, balance(database, SECOND));
        assertEquals(300, balance(database, PLAYER) + balance(database, SECOND));
        assertEquals(40, guildPoints(database, GUILD), "GP is paid once for the guild");
        assertEquals(2, ledgerCount(database, "QUEST_REWARD"));
    }

    @Test
    void aContributorBelowTheThresholdGetsNoShare() throws Exception {
        Path database = temp.resolve("economy.db");
        SqliteQuestRepository repository = open(database);
        seedGuild(database, GUILD, PLAYER, SECOND);

        UUID questId = UUID.randomUUID();
        QuestDefinition definition = new QuestDefinition(questId,
                com.dave.nusacore.core.quest.QuestScope.GUILD,
                "Team effort",
                new QuestObjective(QuestObjectiveKind.BLOCK_BREAK, ""),
                10,
                QuestReward.guild(5, 100, List.of(), false),
                5,
                true,
                false,
                NOW);
        apply(repository, new QuestRequest.Create(PLAYER, definition));

        apply(repository, new QuestRequest.Signal(SECOND, QuestObjectiveKind.BLOCK_BREAK, "minecraft:dirt", 2));
        apply(repository, new QuestRequest.Signal(PLAYER, QuestObjectiveKind.BLOCK_BREAK, "minecraft:dirt", 10));

        assertEquals(100, balance(database, PLAYER), "the only eligible contributor takes the whole total");
        assertEquals(0, balance(database, SECOND), "a contributor below the threshold is not paid");
    }

    @Test
    void aGuildQuestSignalFromAGuildlessPlayerIsRefused() throws Exception {
        Path database = temp.resolve("economy.db");
        SqliteQuestRepository repository = open(database);
        UUID questId = UUID.randomUUID();
        QuestDefinition definition = new QuestDefinition(questId,
                com.dave.nusacore.core.quest.QuestScope.GUILD,
                "Guild only",
                new QuestObjective(QuestObjectiveKind.BLOCK_BREAK, ""),
                1,
                QuestReward.guild(1, 0, List.of(), false),
                0,
                true,
                false,
                NOW);
        apply(repository, new QuestRequest.Create(PLAYER, definition));

        QuestResult result = apply(repository,
                new QuestRequest.Signal(THIRD, QuestObjectiveKind.BLOCK_BREAK, "minecraft:dirt", 1));
        assertEquals(QuestResult.Status.NO_GUILD, result.status());
        assertEquals(0, count(database, "SELECT COUNT(*) FROM quest_progress"));
    }

    @Test
    void itemRewardsAreQueuedOnceAndDeliveredOnce() throws Exception {
        Path database = temp.resolve("economy.db");
        SqliteQuestRepository repository = open(database);
        UUID questId = UUID.randomUUID();
        apply(repository, createPersonal(questId, 1, 0,
                List.of(new QuestItemReward("minecraft:diamond", 3))));

        assertEquals(QuestResult.Status.COMPLETED, signal(repository, QuestObjectiveKind.BLOCK_BREAK, "minecraft:stone", 1).status());

        List<QuestRepository.PendingItem> pending = repository.pendingItems(PLAYER).join().valueOrNull();
        assertNotNull(pending);
        assertEquals(1, pending.size());
        assertEquals("minecraft:diamond", pending.get(0).itemId());
        assertEquals(3, pending.get(0).count());

        StorageResult<Integer> delivered = repository.markDelivered(
                pending.stream().map(QuestRepository.PendingItem::id).toList(), NOW).join();
        assertTrue(delivered.ok(), delivered.detail());
        assertEquals(1, delivered.valueOrNull());
        assertTrue(repository.pendingItems(PLAYER).join().valueOrNull().isEmpty());
        assertEquals(0, repository.markDelivered(
                pending.stream().map(QuestRepository.PendingItem::id).toList(), NOW).join().valueOrNull(),
                "delivering the same ids twice changes nothing");
    }

    @Test
    void deletingAQuestRemovesItsProgressAndContributions() throws Exception {
        Path database = temp.resolve("economy.db");
        SqliteQuestRepository repository = open(database);
        seedGuild(database, GUILD, PLAYER);
        UUID questId = UUID.randomUUID();
        QuestDefinition definition = new QuestDefinition(questId,
                com.dave.nusacore.core.quest.QuestScope.GUILD,
                "Temporary",
                new QuestObjective(QuestObjectiveKind.BLOCK_BREAK, ""),
                10,
                QuestReward.guild(1, 0, List.of(), false),
                0,
                true,
                false,
                NOW);
        apply(repository, new QuestRequest.Create(PLAYER, definition));
        apply(repository, new QuestRequest.Signal(PLAYER, QuestObjectiveKind.BLOCK_BREAK, "minecraft:dirt", 2));
        assertEquals(1, count(database, "SELECT COUNT(*) FROM quest_contributions"));

        assertResult(QuestResult.Status.DELETED, apply(repository, new QuestRequest.Delete(PLAYER, questId)));

        assertEquals(0, count(database, "SELECT COUNT(*) FROM quests"));
        assertEquals(0, count(database, "SELECT COUNT(*) FROM quest_progress"));
        assertEquals(0, count(database, "SELECT COUNT(*) FROM quest_contributions"));
    }

    @Test
    void anAdminGrantAdvancesProgressAndCompletesTheQuest() throws Exception {
        Path database = temp.resolve("economy.db");
        SqliteQuestRepository repository = open(database);
        UUID questId = UUID.randomUUID();
        apply(repository, createPersonal(questId, 5, 80, List.of()));

        assertEquals(QuestResult.Status.COMPLETED,
                apply(repository, new QuestRequest.Grant(PLAYER, PLAYER, questId, 5)).status());
        assertEquals(80, balance(database, PLAYER));
        assertEquals(5, progress(database, questId, PLAYER));
    }

    @Test
    void aSignalThatMatchesNothingIsNoMatchAndWritesNothing() throws Exception {
        Path database = temp.resolve("economy.db");
        SqliteQuestRepository repository = open(database);
        apply(repository, createPersonal(UUID.randomUUID(), 1, 10, List.of()));

        QuestResult result = signal(repository, QuestObjectiveKind.ENTITY_KILL, "minecraft:creeper", 1);
        assertEquals(QuestResult.Status.NO_MATCH, result.status());
        assertEquals(0, count(database, "SELECT COUNT(*) FROM quest_progress"));
    }

    @Test
    void aCompletionIsReportedEvenWhenAnotherQuestOnlyProgresses() throws Exception {
        Path database = temp.resolve("economy.db");
        SqliteQuestRepository repository = open(database);
        UUID first = UUID.fromString("11111111-1111-1111-1111-111111111111");
        UUID second = UUID.fromString("22222222-2222-2222-2222-222222222222");
        apply(repository, createPersonal(first, 1, 10, List.of()));
        apply(repository, createPersonal(second, 10, 10, List.of()));

        QuestResult result = signal(repository, QuestObjectiveKind.BLOCK_BREAK, "minecraft:stone", 1);

        assertEquals(QuestResult.Status.COMPLETED, result.status());
        assertEquals(first, result.quest().id(),
                "the completion must not be hidden by a later quest that merely progressed");
    }

    @Test
    void theQuestStateSurvivesAReopen() throws Exception {
        Path database = temp.resolve("economy.db");
        SqliteQuestRepository first = open(database);
        UUID questId = UUID.randomUUID();
        apply(first, createPersonal(questId, 4, 60, List.of()));
        signal(first, QuestObjectiveKind.BLOCK_BREAK, "minecraft:stone", 4);
        first.close();
        opened.remove(first);

        SqliteQuestRepository second = open(database);
        QuestRepository.QuestSnapshot snapshot = second.loadAll().join().valueOrNull();
        assertNotNull(snapshot);
        assertTrue(snapshot.complete());
        assertEquals(1, snapshot.state().definitions().size());
        assertEquals(60, balance(database, PLAYER));
        assertTrue(snapshot.state().progress(questId, PLAYER).rewarded());
    }

    @Test
    void theQuestSchemaSharesTheEconomyFileWithoutTouchingOtherVersions() throws Exception {
        Path database = temp.resolve("economy.db");
        grant(database, PLAYER, 10);
        SqliteQuestRepository repository = open(database);
        apply(repository, createPersonal(UUID.randomUUID(), 1, 1, List.of()));

        try (Connection connection = source(database).getConnection()) {
            assertEquals(CurrencySchema.CURRENT_VERSION, CurrencySchema.readVersion(connection),
                "the wallet schema version is untouched");
            assertEquals(GuildSchema.CURRENT_VERSION, GuildSchema.readVersion(connection));
            assertEquals(QuestSchema.CURRENT_VERSION, QuestSchema.readVersion(connection));
        }
    }

    // ---------------------------------------------------------------------------------------------------------
    // Player contracts
    // ---------------------------------------------------------------------------------------------------------

    @Test
    void aContractTakesTheEscrowAtPublishAndPaysExactlyThatToTheTaker() throws Exception {
        Path database = temp.resolve("economy.db");
        SqliteQuestRepository repository = open(database);
        grant(database, PLAYER, 500);

        assertResult(QuestResult.Status.PUBLISHED,
                apply(repository, new QuestRequest.Publish(PLAYER, "Escort the cart",
                        QuestObjectiveKind.BLOCK_BREAK, "minecraft:stone", 4, 200)));
        assertEquals(300, balance(database, PLAYER), "the reward leaves the publisher when the contract is written");
        assertEquals(1, ledgerCount(database, "QUEST_ESCROW"));

        assertResult(QuestResult.Status.TAKEN,
                apply(repository, new QuestRequest.Take(SECOND, "Escort the cart")));
        assertEquals(QuestResult.Status.COMPLETED, apply(repository,
                new QuestRequest.Signal(SECOND, QuestObjectiveKind.BLOCK_BREAK, "minecraft:stone", 4)).status());

        assertEquals(200, balance(database, SECOND), "the taker is paid the escrow");
        assertEquals(300, balance(database, PLAYER), "and the publisher pays nothing more");
        assertEquals(1, ledgerCount(database, "QUEST_REWARD"));
    }

    @Test
    void thePublishersOwnWorkNeverAdvancesTheirContract() throws Exception {
        Path database = temp.resolve("economy.db");
        SqliteQuestRepository repository = open(database);
        grant(database, PLAYER, 500);
        apply(repository, new QuestRequest.Publish(PLAYER, "Escort the cart", QuestObjectiveKind.BLOCK_BREAK,
                "minecraft:stone", 4, 200));

        apply(repository, new QuestRequest.Signal(PLAYER, QuestObjectiveKind.BLOCK_BREAK, "minecraft:stone", 4));

        assertEquals(-1, progress(database, contractId(repository), PLAYER), "no progress row for the publisher");
        assertEquals(300, balance(database, PLAYER));
    }

    @Test
    void aContractBelongsToOneTakerOnly() throws Exception {
        Path database = temp.resolve("economy.db");
        SqliteQuestRepository repository = open(database);
        grant(database, PLAYER, 500);
        apply(repository, new QuestRequest.Publish(PLAYER, "Escort the cart", QuestObjectiveKind.BLOCK_BREAK,
                "minecraft:stone", 4, 200));

        assertResult(QuestResult.Status.TAKEN,
                apply(repository, new QuestRequest.Take(SECOND, "Escort the cart")));
        assertResult(QuestResult.Status.CONTRACT_TAKEN,
                apply(repository, new QuestRequest.Take(THIRD, "Escort the cart")));
    }

    @Test
    void thePublisherCannotTakeTheirOwnContract() throws Exception {
        Path database = temp.resolve("economy.db");
        SqliteQuestRepository repository = open(database);
        grant(database, PLAYER, 500);
        apply(repository, new QuestRequest.Publish(PLAYER, "Escort the cart", QuestObjectiveKind.BLOCK_BREAK,
                "minecraft:stone", 4, 200));

        assertResult(QuestResult.Status.OWN_CONTRACT,
                apply(repository, new QuestRequest.Take(PLAYER, "Escort the cart")));
        assertTrue(contracts(repository).get(0).open(), "it stays on the board");
    }

    @Test
    void aPublishBeyondTheWalletWritesNothing() throws Exception {
        Path database = temp.resolve("economy.db");
        SqliteQuestRepository repository = open(database);
        grant(database, PLAYER, 50);

        assertResult(QuestResult.Status.NOT_ENOUGH_SCRIP,
                apply(repository, new QuestRequest.Publish(PLAYER, "Escort the cart",
                        QuestObjectiveKind.BLOCK_BREAK, "minecraft:stone", 4, 200)));

        assertTrue(contracts(repository).isEmpty(), "no contract was written");
        assertEquals(50, balance(database, PLAYER), "and nothing was charged");
        assertEquals(0, ledgerCount(database, "QUEST_ESCROW"));
    }

    @Test
    void releasingPutsTheContractBackOnTheBoard() throws Exception {
        Path database = temp.resolve("economy.db");
        SqliteQuestRepository repository = open(database);
        grant(database, PLAYER, 500);
        apply(repository, new QuestRequest.Publish(PLAYER, "Escort the cart", QuestObjectiveKind.BLOCK_BREAK,
                "minecraft:stone", 4, 200));
        apply(repository, new QuestRequest.Take(SECOND, "Escort the cart"));

        assertResult(QuestResult.Status.RELEASED,
                apply(repository, new QuestRequest.Release(SECOND, "Escort the cart")));

        assertTrue(contracts(repository).get(0).open());
        assertResult(QuestResult.Status.TAKEN,
                apply(repository, new QuestRequest.Take(THIRD, "Escort the cart")));
        assertTrue(contracts(repository).get(0).taken(), "someone else may take it now");
    }

    @Test
    void cancellingRefundsThePublisherAndClosesTheContract() throws Exception {
        Path database = temp.resolve("economy.db");
        SqliteQuestRepository repository = open(database);
        grant(database, PLAYER, 500);
        apply(repository, new QuestRequest.Publish(PLAYER, "Escort the cart", QuestObjectiveKind.BLOCK_BREAK,
                "minecraft:stone", 4, 200));

        assertResult(QuestResult.Status.CANCELLED,
                apply(repository, new QuestRequest.Cancel(PLAYER, "Escort the cart")));

        assertEquals(500, balance(database, PLAYER), "the escrow came back");
        assertTrue(contracts(repository).isEmpty(), "a cancelled contract is gone, not left on the board");
        assertEquals(1, ledgerCount(database, "QUEST_ESCROW_REFUND"));
    }

    @Test
    void aFinishedContractCannotBeCancelled() throws Exception {
        Path database = temp.resolve("economy.db");
        SqliteQuestRepository repository = open(database);
        grant(database, PLAYER, 500);
        apply(repository, new QuestRequest.Publish(PLAYER, "Escort the cart", QuestObjectiveKind.BLOCK_BREAK,
                "minecraft:stone", 4, 200));
        apply(repository, new QuestRequest.Take(SECOND, "Escort the cart"));
        apply(repository, new QuestRequest.Signal(SECOND, QuestObjectiveKind.BLOCK_BREAK, "minecraft:stone", 4));

        assertResult(QuestResult.Status.CONTRACT_DONE,
                apply(repository, new QuestRequest.Cancel(PLAYER, "Escort the cart")));

        assertEquals(300, balance(database, PLAYER), "the money already belongs to the taker");
        assertEquals(200, balance(database, SECOND));
    }

    @Test
    void aContractIsNotOfferedAsAnAdministratorQuest() throws Exception {
        Path database = temp.resolve("economy.db");
        SqliteQuestRepository repository = open(database);
        grant(database, PLAYER, 500);
        apply(repository, new QuestRequest.Publish(PLAYER, "Escort the cart", QuestObjectiveKind.BLOCK_BREAK,
                "minecraft:stone", 4, 200));

        QuestRepository.QuestSnapshot snapshot = repository.loadAll().join().valueOrNull();
        assertTrue(snapshot.state().definitions().isEmpty(), "the quest list holds administrator quests only");
        assertEquals(1, snapshot.state().contracts().size());
        assertEquals(200, snapshot.state().contracts().get(0).escrow());
        assertEquals(PLAYER, snapshot.state().contracts().get(0).publisherId());
    }

    private static List<QuestDefinition> contracts(SqliteQuestRepository repository) {
        return repository.loadAll().join().valueOrNull().state().contracts();
    }

    private static UUID contractId(SqliteQuestRepository repository) {
        return contracts(repository).get(0).id();
    }

    // ---------------------------------------------------------------------------------------------------------
    // Administrator edits
    // ---------------------------------------------------------------------------------------------------------

    @Test
    void anEditKeepsProgressAndAnInactiveQuestStopsCounting() throws Exception {
        Path database = temp.resolve("economy.db");
        SqliteQuestRepository repository = open(database);
        UUID questId = UUID.randomUUID();
        apply(repository, createPersonal(questId, 10, 50, List.of()));
        signal(repository, QuestObjectiveKind.BLOCK_BREAK, "minecraft:stone", 3);

        QuestDefinition before = repository.loadAll().join().valueOrNull().state().definition(questId).orElseThrow();
        assertResult(QuestResult.Status.UPDATED, apply(repository,
                new QuestRequest.Update(before.withTitle("Batu baru").withTarget(20).withActive(false))));

        QuestDefinition after = repository.loadAll().join().valueOrNull().state().definition(questId).orElseThrow();
        assertEquals("Batu baru", after.title());
        assertEquals(20, after.target());
        assertFalse(after.active());
        assertEquals(3, progress(database, questId, PLAYER), "the count survives the edit");

        assertResult(QuestResult.Status.NO_MATCH, signal(repository, QuestObjectiveKind.BLOCK_BREAK,
                "minecraft:stone", 1));
        assertEquals(3, progress(database, questId, PLAYER), "an inactive quest no longer counts");
    }

    // ---------------------------------------------------------------------------------------------------------

    private SqliteQuestRepository open(Path database) throws SQLException {
        SqliteQuestRepository repository =
                SqliteQuestRepository.open(database, CLOCK, Executors.newSingleThreadExecutor());
        opened.add(repository);
        StorageResult<QuestRepository.QuestSnapshot> loaded = repository.loadAll().join();
        assertTrue(loaded.ok(), loaded.detail());
        return repository;
    }

    private static QuestRequest createPersonal(UUID questId, long target, long scrip, List<QuestItemReward> items) {
        QuestDefinition definition = QuestDefinition.personal(questId, "Test quest " + questId.toString().substring(0, 4),
                new QuestObjective(QuestObjectiveKind.BLOCK_BREAK, ""), target,
                QuestReward.personal(0, scrip, items), NOW);
        return new QuestRequest.Create(PLAYER, definition);
    }

    private static QuestResult signal(SqliteQuestRepository repository, QuestObjectiveKind kind, String subject,
            long amount) {
        return apply(repository, new QuestRequest.Signal(PLAYER, kind, subject, amount));
    }

    private static QuestResult apply(SqliteQuestRepository repository, QuestRequest request) {
        StorageResult<QuestRepository.QuestApplyResult> result = repository.apply(request).join();
        assertTrue(result.ok(), result.detail());
        return result.valueOrNull().result();
    }

    private static void assertResult(QuestResult.Status expected, QuestResult actual) {
        assertEquals(expected, actual.status(), String.valueOf(actual.detail()));
    }

    /** Gives a player Scrip the same way the server does, through the real wallet repository. */
    private void grant(Path database, UUID player, long amount) throws SQLException {
        SqliteCurrencyRepository currency = SqliteCurrencyRepository.open(database,
                Executors.newSingleThreadExecutor());
        try {
            assertTrue(currency.loadAll().join().ok());
            StorageResult<?> applied = currency.apply(new CurrencyMutation(
                    UUID.randomUUID(), player, amount, CurrencyReason.ADMIN_GRANT, null, NOW)).join();
            assertTrue(applied.ok(), applied.detail());
        } finally {
            currency.close();
        }
    }

    /** Writes a guild and its members directly, so a guild-scope quest has something to resolve against. */
    private static void seedGuild(Path database, UUID guildId, UUID... members) throws SQLException {
        SqliteGuildRepository.open(database, com.dave.nusacore.core.guild.GuildConfig.unconfigured(), CLOCK,
                Executors.newSingleThreadExecutor()).close();
        try (Connection connection = source(database).getConnection()) {
            try (PreparedStatement statement = connection.prepareStatement(
                    "INSERT INTO guilds (id, name, name_key, description, purchase_price, purchase_operation_id,"
                            + " created_at) VALUES (?, ?, ?, '', 0, ?, ?)")) {
                statement.setString(1, guildId.toString());
                statement.setString(2, "Testers");
                statement.setString(3, "testers");
                statement.setString(4, UUID.randomUUID().toString());
                statement.setString(5, NOW.toString());
                statement.executeUpdate();
            }
            for (int index = 0; index < members.length; index++) {
                try (PreparedStatement statement = connection.prepareStatement(
                        "INSERT INTO guild_members (guild_id, player_uuid, role, joined_at) VALUES (?, ?, ?, ?)")) {
                    statement.setString(1, guildId.toString());
                    statement.setString(2, members[index].toString());
                    statement.setString(3, index == 0 ? "OWNER" : "MEMBER");
                    statement.setString(4, NOW.toString());
                    statement.executeUpdate();
                }
            }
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

    private static long guildPoints(Path database, UUID guildId) throws SQLException {
        try (Connection connection = source(database).getConnection();
                PreparedStatement statement = connection.prepareStatement(
                        "SELECT points FROM quest_guild_points WHERE guild_id = ?")) {
            statement.setString(1, guildId.toString());
            try (ResultSet row = statement.executeQuery()) {
                return row.next() ? row.getLong(1) : 0L;
            }
        }
    }

    private static long progress(Path database, UUID questId, UUID owner) throws SQLException {
        try (Connection connection = source(database).getConnection();
                PreparedStatement statement = connection.prepareStatement(
                        "SELECT progress FROM quest_progress WHERE quest_id = ? AND owner_id = ?")) {
            statement.setString(1, questId.toString());
            statement.setString(2, owner.toString());
            try (ResultSet row = statement.executeQuery()) {
                return row.next() ? row.getLong(1) : -1L;
            }
        }
    }

    private static int ledgerCount(Path database, String reason) throws SQLException {
        try (Connection connection = source(database).getConnection();
                PreparedStatement statement = connection.prepareStatement(
                        "SELECT COUNT(*) FROM currency_transactions WHERE reason = ?")) {
            statement.setString(1, reason);
            try (ResultSet row = statement.executeQuery()) {
                return row.next() ? row.getInt(1) : -1;
            }
        }
    }

    private static int count(Path database, String sql) throws SQLException {
        try (Connection connection = source(database).getConnection();
                Statement statement = connection.createStatement();
                ResultSet result = statement.executeQuery(sql)) {
            return result.next() ? result.getInt(1) : -1;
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
