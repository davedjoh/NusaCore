package com.dave.nusacore.core.storage.sqlite;

import com.dave.nusacore.core.currency.CurrencyBalanceSink;
import com.dave.nusacore.core.currency.CurrencyBalanceSink.CommittedBalance;
import com.dave.nusacore.core.currency.CurrencyReason;
import com.dave.nusacore.core.quest.QuestDefinition;
import com.dave.nusacore.core.quest.QuestItemReward;
import com.dave.nusacore.core.quest.QuestObjective;
import com.dave.nusacore.core.quest.QuestObjectiveKind;
import com.dave.nusacore.core.quest.QuestProgress;
import com.dave.nusacore.core.quest.QuestRepository;
import com.dave.nusacore.core.quest.QuestRequest;
import com.dave.nusacore.core.quest.QuestResult;
import com.dave.nusacore.core.quest.QuestReward;
import com.dave.nusacore.core.quest.QuestRules;
import com.dave.nusacore.core.quest.QuestScope;
import com.dave.nusacore.core.quest.QuestState;
import com.dave.nusacore.core.storage.StorageFailure;
import com.dave.nusacore.core.storage.StorageResult;
import org.sqlite.SQLiteDataSource;

import java.io.File;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * SQLite implementation of quests over the economy database.
 *
 * <p>Like the guild repository, this class owns the decision rather than only the write. Inside one {@code IMMEDIATE}
 * transaction it reads the current quests, guild membership, and contributions, runs {@link QuestRules}, applies the
 * result, and reads the state again before committing. That is what makes "the player is in the guild", "this
 * contributor is eligible", "the reward is paid once", and "the Scrip is really in the wallet" true at the moment of
 * the write rather than at the moment a command was parsed.
 *
 * <p>Guild membership is read from the guild tables in this same database, so a membership change cannot race the
 * progress it would authorise.
 *
 * <p>The database is {@code nusacore-currency.db} for the same reason guilds are: a completion pays Scrip, adds GP,
 * records progress, and queues item rewards, and those must commit together or not at all (GQ-006, GQ-009, GQ-026).
 */
public final class SqliteQuestRepository implements QuestRepository {
    private static final long CLOSE_TIMEOUT_SECONDS = 10;

    private final ExecutorService executor;
    private final Clock clock;
    private final AtomicBoolean closed = new AtomicBoolean();
    private final AtomicBoolean ready = new AtomicBoolean();
    private final Object shutdownLock = new Object();
    private final Set<Pending<?>> pending = ConcurrentHashMap.newKeySet();
    private final CurrencyBalanceSink currencyBalances;
    private volatile SQLiteDataSource source;
    private final CompletableFuture<StorageResult<Path>> openFuture = new CompletableFuture<>();

    private SqliteQuestRepository(Clock clock, ExecutorService executor, CurrencyBalanceSink currencyBalances) {
        this.clock = Objects.requireNonNull(clock, "clock");
        this.executor = Objects.requireNonNull(executor, "executor");
        this.currencyBalances = Objects.requireNonNull(currencyBalances, "currencyBalances");
    }

    /** Opens the database on a dedicated worker thread and waits for the schema. */
    public static SqliteQuestRepository open(Path database, Clock clock, String threadName) throws SQLException {
        return open(database, clock, threadName, CurrencyBalanceSink.NONE);
    }

    /** Opens the database on a dedicated worker thread, reporting each committed wallet leg to {@code currencyBalances}. */
    public static SqliteQuestRepository open(Path database, Clock clock, String threadName,
            CurrencyBalanceSink currencyBalances) throws SQLException {
        Objects.requireNonNull(database, "database");
        SqliteQuestRepository repository = new SqliteQuestRepository(clock, newSingleWorker(threadName),
                currencyBalances);
        try {
            repository.prepare(database);
        } catch (SQLException | RuntimeException failure) {
            repository.close();
            throw failure;
        }
        repository.openFuture.complete(StorageResult.success(database));
        return repository;
    }

    /** Opens the database on a caller-supplied worker, for tests and for the server session. */
    public static SqliteQuestRepository open(Path database, Clock clock, ExecutorService executor)
            throws SQLException {
        return open(database, clock, executor, CurrencyBalanceSink.NONE);
    }

    public static SqliteQuestRepository open(Path database, Clock clock, ExecutorService executor,
            CurrencyBalanceSink currencyBalances) throws SQLException {
        Objects.requireNonNull(database, "database");
        SqliteQuestRepository repository = new SqliteQuestRepository(clock, executor, currencyBalances);
        try {
            repository.prepare(database);
        } catch (SQLException | RuntimeException failure) {
            repository.close();
            throw failure;
        }
        repository.openFuture.complete(StorageResult.success(database));
        return repository;
    }

    /** Opens the database without blocking the caller. */
    public static SqliteQuestRepository openAsync(Path database, Clock clock, String threadName) {
        return openAsync(database, clock, threadName, CurrencyBalanceSink.NONE);
    }

    public static SqliteQuestRepository openAsync(Path database, Clock clock, String threadName,
            CurrencyBalanceSink currencyBalances) {
        Objects.requireNonNull(database, "database");
        SqliteQuestRepository repository = new SqliteQuestRepository(clock, newSingleWorker(threadName),
                currencyBalances);
        repository.submit(() -> {
            try {
                repository.prepare(database);
                return StorageResult.success(database);
            } catch (SQLException | RuntimeException failure) {
                StorageResult<Path> result = StorageResult.failure(StorageFailure.FAILURE,
                        failure.getMessage() == null ? failure.toString() : failure.getMessage());
                repository.failInitialization();
                return result;
            }
        }, repository.openFuture);
        return repository;
    }

    private static ExecutorService newSingleWorker(String threadName) {
        return Executors.newSingleThreadExecutor(runnable -> {
            Thread thread = new Thread(runnable, threadName);
            thread.setDaemon(true);
            return thread;
        });
    }

    public CompletableFuture<StorageResult<Path>> openFuture() {
        return openFuture;
    }

    public boolean ready() {
        return ready.get();
    }

    private void failInitialization() {
        if (closed.compareAndSet(false, true)) {
            executor.shutdown();
        }
    }

    @Override
    public CompletableFuture<StorageResult<QuestSnapshot>> loadAll() {
        return submit(this::loadAllNow).thenApply(result -> {
            if (result.ok()) ready.set(true);
            return result;
        });
    }

    @Override
    public CompletableFuture<StorageResult<QuestApplyResult>> apply(QuestRequest request) {
        Objects.requireNonNull(request, "request");
        return submit(() -> applyNow(request));
    }

    @Override
    public CompletableFuture<StorageResult<List<PendingItem>>> pendingItems(UUID player) {
        Objects.requireNonNull(player, "player");
        return submit(() -> pendingItemsNow(player));
    }

    @Override
    public CompletableFuture<StorageResult<Integer>> markDelivered(List<Long> ids, Instant at) {
        Objects.requireNonNull(ids, "ids");
        Objects.requireNonNull(at, "at");
        return submit(() -> markDeliveredNow(ids, at));
    }

    @Override
    public void close() {
        if (!closed.compareAndSet(false, true)) return;
        List<Runnable> queued;
        synchronized (shutdownLock) {
            queued = executor.shutdownNow();
        }
        for (Runnable task : queued) {
            if (task instanceof Pending<?> pendingTask) pendingTask.cancel();
        }
        try {
            if (!executor.awaitTermination(CLOSE_TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                for (Pending<?> task : pending) task.cancel();
                executor.shutdownNow();
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            for (Pending<?> task : pending) task.cancel();
            executor.shutdownNow();
        }
    }

    private void prepare(Path database) throws SQLException {
        Path parent = database.toAbsolutePath().getParent();
        if (parent != null) {
            File directory = parent.toFile();
            if (!directory.isDirectory() && !directory.mkdirs() && !directory.isDirectory()) {
                throw new SQLException("cannot create economy database directory: " + directory);
            }
        }
        SQLiteDataSource prepared = SqliteDataSourceFactory.create(database);
        try (Connection connection = prepared.getConnection()) {
            QuestSchema.apply(connection);
        }
        source = prepared;
    }

    // ---------------------------------------------------------------------------------------------------------
    // Read
    // ---------------------------------------------------------------------------------------------------------

    private StorageResult<QuestSnapshot> loadAllNow() throws SQLException {
        try (Connection connection = source.getConnection()) {
            Loaded loaded = readState(connection);
            return StorageResult.success(new QuestSnapshot(loaded.state(), loaded.unreadable()));
        }
    }

    private record Loaded(QuestState state, List<String> unreadable) {
    }

    private static Loaded readState(Connection connection) throws SQLException {
        List<String> unreadable = new ArrayList<>();

        List<QuestDefinition> definitions = new ArrayList<>();
        try (Statement statement = connection.createStatement();
                ResultSet rows = statement.executeQuery(
                        "SELECT id, scope, title, objective_kind, objective_subject, target, reward_points,"
                                + " reward_scrip, reward_items, share_items, min_contribution, active, daily,"
                                + " created_at, publisher_id, escrow_scrip, taken_by FROM quests")) {
            while (rows.next()) {
                String id = rows.getString(1);
                try {
                    definitions.add(new QuestDefinition(
                            UUID.fromString(id),
                            QuestScope.valueOf(rows.getString(2)),
                            rows.getString(3),
                            new QuestObjective(QuestObjectiveKind.valueOf(rows.getString(4)), rows.getString(5)),
                            rows.getLong(6),
                            new QuestReward(rows.getLong(7), rows.getLong(8),
                                    QuestItemCodec.decode(rows.getString(9)), rows.getInt(10) != 0),
                            rows.getLong(11),
                            rows.getInt(12) != 0,
                            rows.getInt(13) != 0,
                            Instant.parse(rows.getString(14)),
                            uuidOrNull(rows.getString(15)),
                            rows.getLong(16),
                            uuidOrNull(rows.getString(17))));
                } catch (RuntimeException invalid) {
                    unreadable.add("quest row " + id + ": " + invalid.getMessage());
                }
            }
        }

        List<QuestProgress> progress = new ArrayList<>();
        try (Statement statement = connection.createStatement();
                ResultSet rows = statement.executeQuery(
                        "SELECT quest_id, owner_id, cycle, progress, completed_at, rewarded_at FROM quest_progress")) {
            while (rows.next()) {
                String questId = rows.getString(1);
                String ownerId = rows.getString(2);
                try {
                    progress.add(new QuestProgress(
                            UUID.fromString(questId),
                            UUID.fromString(ownerId),
                            rows.getInt(3),
                            rows.getLong(4),
                            instantOrNull(rows.getString(5)),
                            instantOrNull(rows.getString(6))));
                } catch (RuntimeException invalid) {
                    unreadable.add("quest progress row " + questId + "/" + ownerId + ": " + invalid.getMessage());
                }
            }
        }

        Map<UUID, Long> playerPoints = new HashMap<>();
        try (Statement statement = connection.createStatement();
                ResultSet rows = statement.executeQuery(
                        "SELECT player_uuid, points FROM quest_player_points")) {
            while (rows.next()) {
                try {
                    playerPoints.put(UUID.fromString(rows.getString(1)), rows.getLong(2));
                } catch (RuntimeException invalid) {
                    unreadable.add("quest player points row: " + invalid.getMessage());
                }
            }
        }

        Map<UUID, Long> guildPoints = new HashMap<>();
        try (Statement statement = connection.createStatement();
                ResultSet rows = statement.executeQuery(
                        "SELECT guild_id, points FROM quest_guild_points")) {
            while (rows.next()) {
                try {
                    guildPoints.put(UUID.fromString(rows.getString(1)), rows.getLong(2));
                } catch (RuntimeException invalid) {
                    unreadable.add("quest guild points row: " + invalid.getMessage());
                }
            }
        }

        Map<QuestState.ContributionKey, Long> contributions = new HashMap<>();
        try (Statement statement = connection.createStatement();
                ResultSet rows = statement.executeQuery(
                        "SELECT quest_id, guild_id, player_uuid, amount FROM quest_contributions")) {
            while (rows.next()) {
                try {
                    contributions.put(
                            new QuestState.ContributionKey(
                                    UUID.fromString(rows.getString(1)),
                                    UUID.fromString(rows.getString(2)),
                                    UUID.fromString(rows.getString(3))),
                            rows.getLong(4));
                } catch (RuntimeException invalid) {
                    unreadable.add("quest contribution row: " + invalid.getMessage());
                }
            }
        }

        try {
            return new Loaded(
                    QuestState.of(definitions, progress, playerPoints, guildPoints, contributions),
                    List.copyOf(unreadable));
        } catch (RuntimeException corrupt) {
            List<String> failures = new ArrayList<>(unreadable);
            failures.add(corrupt.getMessage());
            return new Loaded(QuestState.empty(), List.copyOf(failures));
        }
    }

    private static Instant instantOrNull(String text) {
        return text == null ? null : Instant.parse(text);
    }

    private static UUID uuidOrNull(String text) {
        return text == null ? null : UUID.fromString(text);
    }

    private StorageResult<List<PendingItem>> pendingItemsNow(UUID player) throws SQLException {
        List<PendingItem> items = new ArrayList<>();
        try (Connection connection = source.getConnection();
                PreparedStatement statement = connection.prepareStatement(
                        "SELECT id, item_id, count FROM quest_reward_items"
                                + " WHERE player_uuid = ? AND delivered_at IS NULL ORDER BY id")) {
            statement.setString(1, player.toString());
            try (ResultSet rows = statement.executeQuery()) {
                while (rows.next()) {
                    items.add(new PendingItem(rows.getLong(1), player, rows.getString(2), rows.getInt(3)));
                }
            }
        }
        return StorageResult.success(List.copyOf(items));
    }

    private StorageResult<Integer> markDeliveredNow(List<Long> ids, Instant at) throws SQLException {
        if (ids.isEmpty()) {
            return StorageResult.success(0);
        }
        String placeholders = String.join(",", java.util.Collections.nCopies(ids.size(), "?"));
        int updated;
        try (Connection connection = source.getConnection();
                PreparedStatement statement = connection.prepareStatement(
                        "UPDATE quest_reward_items SET delivered_at = ? WHERE delivered_at IS NULL"
                                + " AND id IN (" + placeholders + ")")) {
            statement.setString(1, at.toString());
            for (int index = 0; index < ids.size(); index++) {
                statement.setLong(index + 2, ids.get(index));
            }
            updated = statement.executeUpdate();
        }
        return StorageResult.success(updated);
    }

    // ---------------------------------------------------------------------------------------------------------
    // Write
    // ---------------------------------------------------------------------------------------------------------

    private StorageResult<QuestApplyResult> applyNow(QuestRequest request) throws SQLException {
        try (Connection connection = source.getConnection()) {
            connection.setAutoCommit(false);
            try {
                Loaded loaded = readState(connection);
                if (!loaded.unreadable().isEmpty()) {
                    connection.rollback();
                    return StorageResult.failure(StorageFailure.CORRUPT_ROW, loaded.unreadable().get(0));
                }
                QuestState state = loaded.state();
                Instant now = clock.instant();
                List<UUID> recipients = new ArrayList<>();
                List<CommittedBalance> credits = new ArrayList<>();

                QuestResult result = switch (request) {
                    case QuestRequest.Create create -> createNow(connection, state, create, now);
                    case QuestRequest.Update update -> updateNow(connection, state, update);
                    case QuestRequest.Delete delete -> deleteNow(connection, state, delete);
                    case QuestRequest.Signal signal -> signalNow(connection, state, signal, now, recipients, credits);
                    case QuestRequest.Grant grant -> grantNow(connection, state, grant, now, recipients, credits);
                    case QuestRequest.Publish publish -> publishNow(connection, publish, now, credits);
                    case QuestRequest.Take take -> takeNow(connection, state, take);
                    case QuestRequest.Release release -> releaseNow(connection, state, release, now);
                    case QuestRequest.Cancel cancel -> cancelNow(connection, state, cancel, now, credits);
                };

                Loaded after = readState(connection);
                connection.commit();
                for (CommittedBalance credit : credits) currencyBalances.committed(credit);
                return StorageResult.success(new QuestApplyResult(result, after.state(), recipients));
            } catch (SQLException | RuntimeException failure) {
                connection.rollback();
                throw failure;
            }
        }
    }

    private static QuestResult createNow(Connection connection, QuestState state, QuestRequest.Create create,
            Instant now) throws SQLException {
        QuestDefinition definition = create.definition();
        try {
            QuestRules.validate(definition);
        } catch (IllegalArgumentException invalid) {
            return QuestResult.of(QuestResult.Status.REWARD_INVALID, invalid.getMessage());
        }
        writeDefinition(connection, definition);
        return QuestResult.quest(QuestResult.Status.DEFINED, definition);
    }

    /**
     * Applies an administrator's edit to a quest that already exists.
     *
     * <p>The id and creation instant are part of the definition the command built, so progress rows keep pointing at
     * the same quest. A contract cannot reach here: {@link QuestRequest.Update} refuses one, and this checks the store
     * again so a stale command cannot edit one that appeared in between.
     */
    private static QuestResult updateNow(Connection connection, QuestState state, QuestRequest.Update update)
            throws SQLException {
        QuestDefinition next = update.definition();
        QuestDefinition stored = state.definition(next.id()).orElse(null);
        if (stored == null || stored.contract()) {
            return QuestResult.of(QuestResult.Status.UNKNOWN_QUEST);
        }
        try {
            QuestRules.validate(next);
        } catch (IllegalArgumentException invalid) {
            return QuestResult.of(QuestResult.Status.REWARD_INVALID, invalid.getMessage());
        }
        writeDefinition(connection, next);
        return QuestResult.quest(QuestResult.Status.UPDATED, next);
    }

    /**
     * Writes one definition, inserting it or replacing the stored copy of the same id.
     *
     * <p>Shared by an administrator's quest and a player's contract because they are one row shape: a contract is a
     * personal quest with a publisher, an escrow, and a taker.
     */
    private static void writeDefinition(Connection connection, QuestDefinition definition) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "INSERT INTO quests (id, scope, title, objective_kind, objective_subject, target, reward_points,"
                        + " reward_scrip, reward_items, share_items, min_contribution, active, daily, created_at,"
                        + " publisher_id, escrow_scrip, taken_by)"
                        + " VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)"
                        + " ON CONFLICT(id) DO UPDATE SET scope = excluded.scope, title = excluded.title,"
                        + " objective_kind = excluded.objective_kind,"
                        + " objective_subject = excluded.objective_subject, target = excluded.target,"
                        + " reward_points = excluded.reward_points, reward_scrip = excluded.reward_scrip,"
                        + " reward_items = excluded.reward_items, share_items = excluded.share_items,"
                        + " min_contribution = excluded.min_contribution, active = excluded.active,"
                        + " daily = excluded.daily, publisher_id = excluded.publisher_id,"
                        + " escrow_scrip = excluded.escrow_scrip, taken_by = excluded.taken_by")) {
            statement.setString(1, definition.id().toString());
            statement.setString(2, definition.scope().name());
            statement.setString(3, definition.title());
            statement.setString(4, definition.objective().kind().name());
            statement.setString(5, definition.objective().subject());
            statement.setLong(6, definition.target());
            statement.setLong(7, definition.reward().points());
            statement.setLong(8, definition.reward().scrip());
            statement.setString(9, QuestItemCodec.encode(definition.reward().items()));
            statement.setInt(10, definition.reward().shareItems() ? 1 : 0);
            statement.setLong(11, definition.minContribution());
            statement.setInt(12, definition.active() ? 1 : 0);
            statement.setInt(13, definition.daily() ? 1 : 0);
            statement.setString(14, definition.createdAt().toString());
            statement.setString(15, definition.publisherId() == null ? null : definition.publisherId().toString());
            statement.setLong(16, definition.escrow());
            statement.setString(17, definition.takenBy() == null ? null : definition.takenBy().toString());
            statement.executeUpdate();
        }
    }

    private static QuestResult deleteNow(Connection connection, QuestState state, QuestRequest.Delete delete)
            throws SQLException {
        if (state.definition(delete.questId()).isEmpty()) {
            return QuestResult.of(QuestResult.Status.UNKNOWN_QUEST);
        }
        try (PreparedStatement statement = connection.prepareStatement("DELETE FROM quests WHERE id = ?")) {
            statement.setString(1, delete.questId().toString());
            statement.executeUpdate();
        }
        return QuestResult.of(QuestResult.Status.DELETED);
    }

    // ---------------------------------------------------------------------------------------------------------
    // Player contracts
    // ---------------------------------------------------------------------------------------------------------

    /**
     * Writes a contract and takes the escrow out of the publisher's wallet, in one transaction.
     *
     * <p>The charge happens before the row is written, and both are rolled back together: a publish that cannot be
     * stored cannot leave the publisher poorer, and one that is stored has already been paid for.
     */
    private static QuestResult publishNow(Connection connection, QuestRequest.Publish publish, Instant now,
            List<CommittedBalance> debits) throws SQLException {
        long balance = wallet(connection, publish.publisherId());
        if (balance < publish.escrow()) {
            return QuestResult.of(QuestResult.Status.NOT_ENOUGH_SCRIP, publish.escrow());
        }
        QuestDefinition definition;
        try {
            definition = QuestDefinition.contract(UUID.randomUUID(), publish.publisherId(), publish.title(),
                    new QuestObjective(publish.kind(), publish.subject()), publish.target(), publish.escrow(), now);
            QuestRules.validate(definition);
        } catch (IllegalArgumentException invalid) {
            return QuestResult.of(QuestResult.Status.REWARD_INVALID, invalid.getMessage());
        }
        chargeScrip(connection, publish.publisherId(), publish.escrow(),
                QuestRules.escrowOperationId(definition.id(), publish.publisherId()), definition.id(), now,
                debits);
        writeDefinition(connection, definition);
        return QuestResult.quest(QuestResult.Status.PUBLISHED, definition, definition.escrow());
    }

    /**
     * Puts a contract in one player's hands.
     *
     * <p>The update carries the condition that the row is still untaken, so two players racing reach the database in
     * some order and exactly one of them changes a row. The loser is told the contract is already taken.
     */
    private static QuestResult takeNow(Connection connection, QuestState state, QuestRequest.Take take)
            throws SQLException {
        QuestDefinition open = contractNamed(state, take.title(), QuestDefinition::open);
        if (open == null) {
            QuestDefinition known = contractNamed(state, take.title(), definition -> true);
            return QuestResult.of(known == null ? QuestResult.Status.UNKNOWN_QUEST
                    : QuestResult.Status.CONTRACT_TAKEN, take.title());
        }
        if (take.takerId().equals(open.publisherId())) {
            return QuestResult.of(QuestResult.Status.OWN_CONTRACT);
        }
        try (PreparedStatement statement = connection.prepareStatement(
                "UPDATE quests SET taken_by = ? WHERE id = ? AND taken_by IS NULL")) {
            statement.setString(1, take.takerId().toString());
            statement.setString(2, open.id().toString());
            if (statement.executeUpdate() == 0) {
                return QuestResult.of(QuestResult.Status.CONTRACT_TAKEN);
            }
        }
        return QuestResult.quest(QuestResult.Status.TAKEN, open.withTakenBy(take.takerId()));
    }

    /** Returns a held contract to the board, unless the taker already finished it. */
    private static QuestResult releaseNow(Connection connection, QuestState state, QuestRequest.Release release,
            Instant now) throws SQLException {
        QuestDefinition held = contractNamed(state, release.title(),
                definition -> release.takerId().equals(definition.takenBy()));
        if (held == null) {
            return QuestResult.of(QuestResult.Status.UNKNOWN_QUEST);
        }
        int cycle = held.cycleAt(now);
        if (readProgress(connection, held.id(), release.takerId(), cycle).complete()) {
            return QuestResult.of(QuestResult.Status.CONTRACT_DONE);
        }
        try (PreparedStatement statement = connection.prepareStatement(
                "UPDATE quests SET taken_by = NULL WHERE id = ? AND taken_by = ?")) {
            statement.setString(1, held.id().toString());
            statement.setString(2, release.takerId().toString());
            if (statement.executeUpdate() == 0) {
                return QuestResult.of(QuestResult.Status.UNKNOWN_QUEST);
            }
        }
        return QuestResult.quest(QuestResult.Status.RELEASED, held.withTakenBy(null));
    }

    /**
     * Cancels a contract and refunds the publisher.
     *
     * <p>A finished contract is refused: the escrow already belongs to the taker. An unfinished one may be cancelled
     * even while someone holds it, because the money is still the publisher's.
     */
    private static QuestResult cancelNow(Connection connection, QuestState state, QuestRequest.Cancel cancel,
            Instant now, List<CommittedBalance> credits) throws SQLException {
        QuestDefinition own = contractNamed(state, cancel.title(),
                definition -> cancel.publisherId().equals(definition.publisherId()));
        if (own == null) {
            return QuestResult.of(contractNamed(state, cancel.title(), definition -> true) == null
                    ? QuestResult.Status.UNKNOWN_QUEST : QuestResult.Status.NOT_PUBLISHER);
        }
        if (own.takenBy() != null
                && readProgress(connection, own.id(), own.takenBy(), own.cycleAt(now)).complete()) {
            return QuestResult.of(QuestResult.Status.CONTRACT_DONE);
        }
        creditScrip(connection, cancel.publisherId(), own.escrow(), QuestRules.refundOperationId(own.id()),
                own.id(), now, credits, CurrencyReason.QUEST_ESCROW_REFUND);
        try (PreparedStatement statement = connection.prepareStatement("DELETE FROM quests WHERE id = ?")) {
            statement.setString(1, own.id().toString());
            statement.executeUpdate();
        }
        return QuestResult.quest(QuestResult.Status.CANCELLED, own);
    }

    /** The contract with this title that the filter accepts, oldest first. Titles are matched ignoring case. */
    private static QuestDefinition contractNamed(QuestState state, String title,
            java.util.function.Predicate<QuestDefinition> filter) {
        String wanted = title == null ? "" : title.trim();
        for (QuestDefinition definition : state.contracts()) {
            if (filter.test(definition) && definition.title().equalsIgnoreCase(wanted)) {
                return definition;
            }
        }
        return null;
    }

    private QuestResult signalNow(Connection connection, QuestState state, QuestRequest.Signal signal, Instant now,
            List<UUID> recipients, List<CommittedBalance> credits) throws SQLException {
        List<QuestDefinition> matches = state.matching(signal.kind(), signal.subject());
        List<QuestDefinition> contractMatches = state.matchingContracts(signal.kind(), signal.subject(),
                signal.playerId());
        if (matches.isEmpty() && contractMatches.isEmpty()) {
            return QuestResult.of(QuestResult.Status.NO_MATCH);
        }
        UUID guildId = guildOf(connection, signal.playerId());
        QuestResult last = QuestResult.of(QuestResult.Status.NO_MATCH);
        QuestResult completed = null;
        for (QuestDefinition definition : matches) {
            UUID ownerId;
            if (definition.guildScope()) {
                if (guildId == null) {
                    last = QuestResult.of(QuestResult.Status.NO_GUILD);
                    continue;
                }
                ownerId = guildId;
            } else {
                ownerId = signal.playerId();
            }
            last = advanceAndMaybeReward(connection, definition, ownerId, signal.playerId(), signal.amount(), now,
                    recipients, credits);
            if (last.status() == QuestResult.Status.COMPLETED && completed == null) {
                // GQ-010 lets one activity advance a personal and a guild quest. The caller reports one answer, so a
                // completion must not be hidden by a later quest that merely progressed.
                completed = last;
            }
        }
        for (QuestDefinition contract : contractMatches) {
            // A contract counts only for the player holding it, and its progress belongs to that player alone.
            QuestResult applied = advanceAndMaybeReward(connection, contract, signal.playerId(), signal.playerId(),
                    signal.amount(), now, recipients, credits);
            last = applied;
            if (applied.status() == QuestResult.Status.COMPLETED && completed == null) {
                completed = applied;
            }
        }
        return completed != null ? completed : last;
    }

    private QuestResult grantNow(Connection connection, QuestState state, QuestRequest.Grant grant, Instant now,
            List<UUID> recipients, List<CommittedBalance> credits) throws SQLException {
        QuestDefinition definition = state.definition(grant.questId()).orElse(null);
        if (definition == null) {
            return QuestResult.of(QuestResult.Status.UNKNOWN_QUEST);
        }
        UUID ownerId;
        if (definition.guildScope()) {
            UUID guildId = guildOf(connection, grant.playerId());
            if (guildId == null) {
                return QuestResult.of(QuestResult.Status.NO_GUILD);
            }
            ownerId = guildId;
        } else {
            ownerId = grant.playerId();
        }
        return advanceAndMaybeReward(connection, definition, ownerId, grant.playerId(), grant.amount(), now,
                recipients, credits);
    }

    private QuestResult advanceAndMaybeReward(Connection connection, QuestDefinition definition, UUID ownerId,
            UUID contributor, long amount, Instant now, List<UUID> recipients, List<CommittedBalance> credits)
            throws SQLException {
        int cycle = definition.cycleAt(now);
        QuestProgress current = readProgress(connection, definition.id(), ownerId, cycle);
        if (current.rewarded()) {
            return QuestResult.quest(QuestResult.Status.ALREADY_REWARDED, definition);
        }
        if (current.complete()) {
            return QuestResult.quest(QuestResult.Status.ALREADY_COMPLETE, definition);
        }
        QuestRules.Advance advance = QuestRules.advance(current, definition.target(), amount, now);
        writeProgress(connection, advance.progress());
        if (definition.guildScope()) {
            addContribution(connection, definition.id(), ownerId, contributor, amount);
        }
        if (advance.completedNow()) {
            payReward(connection, definition, ownerId, cycle, now, recipients, credits);
            return QuestResult.quest(QuestResult.Status.COMPLETED, definition, definition.target());
        }
        return QuestResult.quest(QuestResult.Status.PROGRESSED, definition, advance.progress().progress());
    }

    // ---------------------------------------------------------------------------------------------------------
    // Reward, inside the same transaction
    // ---------------------------------------------------------------------------------------------------------

    private static void payReward(Connection connection, QuestDefinition definition, UUID ownerId, int cycle,
            Instant now, List<UUID> recipients, List<CommittedBalance> credits) throws SQLException {
        QuestProgress current = readProgress(connection, definition.id(), ownerId, cycle);
        if (current.rewarded()) {
            return;
        }
        QuestReward reward = definition.reward();

        if (definition.guildScope()) {
            Map<UUID, Long> contributions = readContributions(connection, definition.id(), ownerId);

            if (reward.points() > 0) {
                addGuildPoints(connection, ownerId, reward.points());
            }

            for (Map.Entry<UUID, Long> share : QuestRules.scripShares(definition, contributions).entrySet()) {
                creditScrip(connection, share.getKey(), share.getValue(),
                        QuestRules.rewardOperationId(definition.id(), share.getKey(), cycle),
                        definition.id(), now, credits);
            }

            for (Map.Entry<UUID, Map<String, Long>> allocation
                    : QuestRules.itemAllocations(definition, contributions).entrySet()) {
                for (Map.Entry<String, Long> item : allocation.getValue().entrySet()) {
                    insertPendingItem(connection, definition.id(), allocation.getKey(), item.getKey(),
                            item.getValue(), now);
                }
                recipients.add(allocation.getKey());
            }
        } else {
            if (reward.points() > 0) {
                addPlayerPoints(connection, ownerId, reward.points());
            }
            creditScrip(connection, ownerId, reward.scrip(),
                    QuestRules.rewardOperationId(definition.id(), ownerId, cycle), definition.id(), now, credits);
            for (QuestItemReward item : reward.items()) {
                insertPendingItem(connection, definition.id(), ownerId, item.itemId(), item.count(), now);
            }
            if (!reward.items().isEmpty()) {
                recipients.add(ownerId);
            }
        }

        markRewarded(connection, definition.id(), ownerId, cycle, now);
    }

    private static void markRewarded(Connection connection, UUID questId, UUID ownerId, int cycle, Instant now)
            throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "UPDATE quest_progress SET rewarded_at = ? WHERE quest_id = ? AND owner_id = ? AND cycle = ?"
                        + " AND rewarded_at IS NULL")) {
            statement.setString(1, now.toString());
            statement.setString(2, questId.toString());
            statement.setString(3, ownerId.toString());
            statement.setInt(4, cycle);
            statement.executeUpdate();
        }
    }

    private static QuestProgress readProgress(Connection connection, UUID questId, UUID ownerId, int cycle)
            throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT progress, completed_at, rewarded_at FROM quest_progress"
                        + " WHERE quest_id = ? AND owner_id = ? AND cycle = ?")) {
            statement.setString(1, questId.toString());
            statement.setString(2, ownerId.toString());
            statement.setInt(3, cycle);
            try (ResultSet row = statement.executeQuery()) {
                if (!row.next()) {
                    return QuestProgress.empty(questId, ownerId);
                }
                return new QuestProgress(questId, ownerId, cycle, row.getLong(1),
                        instantOrNull(row.getString(2)), instantOrNull(row.getString(3)));
            }
        }
    }

    /**
     * Stores progress without ever lowering a stored value.
     *
     * <p>The abort that lost the previous version of this file replaced the row wholesale, so a stale writer could
     * reset a counted value to 0. This writes the maximum of what is stored and what is being written, so a retry can
     * only move forward.
     */
    private static void writeProgress(Connection connection, QuestProgress progress) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "INSERT INTO quest_progress (quest_id, owner_id, cycle, progress, completed_at, rewarded_at)"
                        + " VALUES (?, ?, ?, ?, ?, ?)"
                        + " ON CONFLICT(quest_id, owner_id, cycle) DO UPDATE SET"
                        + " progress = MAX(quest_progress.progress, excluded.progress),"
                        + " completed_at = COALESCE(quest_progress.completed_at, excluded.completed_at),"
                        + " rewarded_at = COALESCE(quest_progress.rewarded_at, excluded.rewarded_at)")) {
            statement.setString(1, progress.questId().toString());
            statement.setString(2, progress.ownerId().toString());
            statement.setInt(3, progress.cycle());
            statement.setLong(4, progress.progress());
            statement.setString(5, progress.completedAt() == null ? null : progress.completedAt().toString());
            statement.setString(6, progress.rewardedAt() == null ? null : progress.rewardedAt().toString());
            statement.executeUpdate();
        }
    }

    private static void addContribution(Connection connection, UUID questId, UUID guildId, UUID player, long amount)
            throws SQLException {
        if (amount <= 0) {
            return;
        }
        try (PreparedStatement statement = connection.prepareStatement(
                "INSERT INTO quest_contributions (quest_id, guild_id, player_uuid, amount) VALUES (?, ?, ?, ?)"
                        + " ON CONFLICT(quest_id, guild_id, player_uuid) DO UPDATE SET"
                        + " amount = quest_contributions.amount + excluded.amount")) {
            statement.setString(1, questId.toString());
            statement.setString(2, guildId.toString());
            statement.setString(3, player.toString());
            statement.setLong(4, amount);
            statement.executeUpdate();
        }
    }

    private static Map<UUID, Long> readContributions(Connection connection, UUID questId, UUID guildId)
            throws SQLException {
        Map<UUID, Long> contributions = new LinkedHashMap<>();
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT player_uuid, amount FROM quest_contributions WHERE quest_id = ? AND guild_id = ?"
                        + " ORDER BY player_uuid")) {
            statement.setString(1, questId.toString());
            statement.setString(2, guildId.toString());
            try (ResultSet rows = statement.executeQuery()) {
                while (rows.next()) {
                    contributions.put(UUID.fromString(rows.getString(1)), rows.getLong(2));
                }
            }
        }
        return contributions;
    }

    private static void addPlayerPoints(Connection connection, UUID player, long points) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "INSERT INTO quest_player_points (player_uuid, points) VALUES (?, ?)"
                        + " ON CONFLICT(player_uuid) DO UPDATE SET points = quest_player_points.points + excluded.points")) {
            statement.setString(1, player.toString());
            statement.setLong(2, points);
            statement.executeUpdate();
        }
    }

    private static void addGuildPoints(Connection connection, UUID guildId, long points) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "INSERT INTO quest_guild_points (guild_id, points) VALUES (?, ?)"
                        + " ON CONFLICT(guild_id) DO UPDATE SET points = quest_guild_points.points + excluded.points")) {
            statement.setString(1, guildId.toString());
            statement.setLong(2, points);
            statement.executeUpdate();
        }
    }

    private static void insertPendingItem(Connection connection, UUID questId, UUID player, String itemId, long count,
            Instant now) throws SQLException {
        if (count <= 0) {
            return;
        }
        try (PreparedStatement statement = connection.prepareStatement(
                "INSERT INTO quest_reward_items (quest_id, player_uuid, item_id, count, awarded_at)"
                        + " VALUES (?, ?, ?, ?, ?)")) {
            statement.setString(1, questId.toString());
            statement.setString(2, player.toString());
            statement.setString(3, itemId);
            statement.setLong(4, count);
            statement.setString(5, now.toString());
            statement.executeUpdate();
        }
    }

    /** The guild one player belongs to, read inside the transaction so membership cannot race. */
    private static UUID guildOf(Connection connection, UUID player) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT guild_id FROM guild_members WHERE player_uuid = ?")) {
            statement.setString(1, player.toString());
            try (ResultSet row = statement.executeQuery()) {
                return row.next() ? UUID.fromString(row.getString(1)) : null;
            }
        }
    }

    // ---------------------------------------------------------------------------------------------------------
    // Wallet, inside the quest transaction
    // ---------------------------------------------------------------------------------------------------------

    private static void creditScrip(Connection connection, UUID player, long amount, UUID operationId, UUID questId,
            Instant now, List<CommittedBalance> credits) throws SQLException {
        creditScrip(connection, player, amount, operationId, questId, now, credits, CurrencyReason.QUEST_REWARD);
    }

    private static void creditScrip(Connection connection, UUID player, long amount, UUID operationId, UUID questId,
            Instant now, List<CommittedBalance> credits, CurrencyReason reason) throws SQLException {
        if (amount == 0) {
            return;
        }
        if (ledgerHas(connection, operationId)) {
            return;
        }
        long before = wallet(connection, player);
        long after = Math.addExact(before, amount);
        writeWallet(connection, player, after);
        long ledgerId = writeLedger(connection, operationId, player, amount, before, after, reason,
                questId.toString(), now);
        credits.add(new CommittedBalance(player, after, ledgerId));
    }

    /**
     * Takes Scrip out of a wallet for a contract escrow.
     *
     * <p>The caller has already checked the balance inside this transaction, so a failure here is arithmetic, not a
     * refusal, and it rolls the whole publish back.
     */
    private static void chargeScrip(Connection connection, UUID player, long amount, UUID operationId, UUID questId,
            Instant now, List<CommittedBalance> debits) throws SQLException {
        if (amount == 0) {
            return;
        }
        if (ledgerHas(connection, operationId)) {
            return;
        }
        long before = wallet(connection, player);
        long after = Math.subtractExact(before, amount);
        if (after < 0) {
            throw new SQLException("contract escrow exceeds the wallet balance");
        }
        writeWallet(connection, player, after);
        long ledgerId = writeLedger(connection, operationId, player, -amount, before, after,
                CurrencyReason.QUEST_ESCROW, questId.toString(), now);
        debits.add(new CommittedBalance(player, after, ledgerId));
    }

    private static boolean ledgerHas(Connection connection, UUID operationId) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT 1 FROM currency_transactions WHERE operation_id = ?")) {
            statement.setString(1, operationId.toString());
            try (ResultSet row = statement.executeQuery()) {
                return row.next();
            }
        }
    }

    private static long wallet(Connection connection, UUID player) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT balance FROM currency_wallets WHERE player_uuid = ?")) {
            statement.setString(1, player.toString());
            try (ResultSet row = statement.executeQuery()) {
                return row.next() ? row.getLong(1) : 0L;
            }
        }
    }

    private static void writeWallet(Connection connection, UUID player, long balance) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "INSERT INTO currency_wallets (player_uuid, balance) VALUES (?, ?)"
                        + " ON CONFLICT(player_uuid) DO UPDATE SET balance = excluded.balance")) {
            statement.setString(1, player.toString());
            statement.setLong(2, balance);
            statement.executeUpdate();
        }
    }

    private static long writeLedger(Connection connection, UUID operationId, UUID player, long delta, long before,
            long after, CurrencyReason reason, String reference, Instant now) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "INSERT INTO currency_transactions (operation_id, player_uuid, delta, balance_before, balance_after,"
                        + " reason, reference, occurred_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?)")) {
            statement.setString(1, operationId.toString());
            statement.setString(2, player.toString());
            statement.setLong(3, delta);
            statement.setLong(4, before);
            statement.setLong(5, after);
            statement.setString(6, reason.name());
            statement.setString(7, reference);
            statement.setString(8, now.toString());
            statement.executeUpdate();
        }
        return LedgerIds.lastInserted(connection);
    }

    // ---------------------------------------------------------------------------------------------------------
    // Worker
    // ---------------------------------------------------------------------------------------------------------

    private <T> CompletableFuture<StorageResult<T>> submit(SqlOperation<T> operation) {
        CompletableFuture<StorageResult<T>> future = new CompletableFuture<>();
        if (closed.get()) {
            future.complete(StorageResult.failure(StorageFailure.CLOSED, "quest storage is closed"));
            return future;
        }
        submit(operation, future);
        return future;
    }

    private <T> void submit(SqlOperation<T> operation, CompletableFuture<StorageResult<T>> future) {
        Pending<T> task = new Pending<>(operation, future);
        synchronized (shutdownLock) {
            if (closed.get()) {
                future.complete(StorageResult.failure(StorageFailure.CLOSED, "quest storage is closed"));
                return;
            }
            pending.add(task);
            try {
                executor.execute(task);
            } catch (RejectedExecutionException rejected) {
                pending.remove(task);
                future.complete(StorageResult.failure(StorageFailure.CLOSED, "quest storage is closed"));
            }
        }
    }

    private final class Pending<T> implements Runnable {
        private final SqlOperation<T> operation;
        private final CompletableFuture<StorageResult<T>> future;
        private final AtomicBoolean cancelled = new AtomicBoolean();
        private volatile boolean started;

        private Pending(SqlOperation<T> operation, CompletableFuture<StorageResult<T>> future) {
            this.operation = operation;
            this.future = future;
        }

        @Override
        public void run() {
            synchronized (shutdownLock) {
                if (cancelled.get() || future.isDone()) {
                    pending.remove(this);
                    return;
                }
                started = true;
            }
            try {
                if (closed.get()) {
                    future.complete(StorageResult.failure(StorageFailure.CLOSED, "quest storage is closed"));
                } else {
                    future.complete(operation.run());
                }
            } catch (SQLException failure) {
                future.complete(StorageResult.failure(StorageFailure.FAILURE, failure.getMessage()));
            } catch (RuntimeException failure) {
                future.complete(StorageResult.failure(StorageFailure.FAILURE, failure.toString()));
            } finally {
                pending.remove(this);
            }
        }

        private void cancel() {
            if (cancelled.compareAndSet(false, true)) {
                future.complete(StorageResult.failure(StorageFailure.CLOSED, started
                        ? "quest storage closed while operation was running; outcome may be unknown"
                        : "quest operation cancelled before it ran"));
                pending.remove(this);
            }
        }
    }

    @FunctionalInterface
    private interface SqlOperation<T> {
        StorageResult<T> run() throws SQLException;
    }
}
