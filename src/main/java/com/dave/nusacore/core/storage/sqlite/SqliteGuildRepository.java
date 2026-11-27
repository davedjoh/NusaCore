package com.dave.nusacore.core.storage.sqlite;

import com.dave.nusacore.core.currency.CurrencyBalanceSink;
import com.dave.nusacore.core.currency.CurrencyBalanceSink.CommittedBalance;
import com.dave.nusacore.core.currency.CurrencyReason;
import com.dave.nusacore.core.guild.Guild;
import com.dave.nusacore.core.guild.GuildConfig;
import com.dave.nusacore.core.guild.GuildRepository;
import com.dave.nusacore.core.guild.GuildRequest;
import com.dave.nusacore.core.guild.GuildResult;
import com.dave.nusacore.core.guild.GuildRole;
import com.dave.nusacore.core.guild.GuildRules;
import com.dave.nusacore.core.guild.GuildState;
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
 * SQLite implementation of guilds over the economy database.
 *
 * <p>The repository owns the whole decision, not just the write. Inside one {@code IMMEDIATE} transaction it reads the
 * current guilds, runs {@link GuildRules}, applies the result, and reads the state again before committing. That is
 * what makes "owner only", "one guild per player", "not full", and "can afford it" true at the moment of the write
 * rather than at the moment a command was parsed.
 *
 * <p>A paid request writes the wallet, the ledger row, and the guild rows in that same transaction, so a purchase can
 * never take Scrip without leaving a guild, and a guild can never exist without its purchase in the ledger.
 */
public final class SqliteGuildRepository implements GuildRepository {
    private static final long CLOSE_TIMEOUT_SECONDS = 10;

    private final ExecutorService executor;
    private final GuildConfig config;
    private final Clock clock;
    private final AtomicBoolean closed = new AtomicBoolean();
    private final AtomicBoolean ready = new AtomicBoolean();
    private final Object shutdownLock = new Object();
    private final Set<Pending<?>> pending = ConcurrentHashMap.newKeySet();
    private final CurrencyBalanceSink currencyBalances;
    private volatile SQLiteDataSource source;
    private final CompletableFuture<StorageResult<Path>> openFuture = new CompletableFuture<>();

    private SqliteGuildRepository(GuildConfig config, Clock clock, ExecutorService executor,
            CurrencyBalanceSink currencyBalances) {
        this.config = Objects.requireNonNull(config, "config");
        this.clock = Objects.requireNonNull(clock, "clock");
        this.executor = Objects.requireNonNull(executor, "executor");
        this.currencyBalances = Objects.requireNonNull(currencyBalances, "currencyBalances");
    }

    /** Opens the database on a dedicated worker thread and waits for the schema. */
    public static SqliteGuildRepository open(Path database, GuildConfig config, Clock clock, String threadName)
            throws SQLException {
        return open(database, config, clock, threadName, CurrencyBalanceSink.NONE);
    }

    /** Opens the database on a dedicated worker thread, reporting each committed wallet leg to {@code currencyBalances}. */
    public static SqliteGuildRepository open(Path database, GuildConfig config, Clock clock, String threadName,
            CurrencyBalanceSink currencyBalances) throws SQLException {
        Objects.requireNonNull(database, "database");
        SqliteGuildRepository repository = new SqliteGuildRepository(config, clock, newSingleWorker(threadName),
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
    public static SqliteGuildRepository open(Path database, GuildConfig config, Clock clock, ExecutorService executor)
            throws SQLException {
        return open(database, config, clock, executor, CurrencyBalanceSink.NONE);
    }

    public static SqliteGuildRepository open(Path database, GuildConfig config, Clock clock, ExecutorService executor,
            CurrencyBalanceSink currencyBalances) throws SQLException {
        Objects.requireNonNull(database, "database");
        SqliteGuildRepository repository = new SqliteGuildRepository(config, clock, executor, currencyBalances);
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
    public static SqliteGuildRepository openAsync(Path database, GuildConfig config, Clock clock,
            String threadName) {
        return openAsync(database, config, clock, threadName, CurrencyBalanceSink.NONE);
    }

    public static SqliteGuildRepository openAsync(Path database, GuildConfig config, Clock clock, String threadName,
            CurrencyBalanceSink currencyBalances) {
        Objects.requireNonNull(database, "database");
        SqliteGuildRepository repository =
                new SqliteGuildRepository(config, clock, newSingleWorker(threadName), currencyBalances);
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
    public CompletableFuture<StorageResult<GuildSnapshot>> loadAll() {
        return submit(this::loadAllNow).thenApply(result -> {
            if (result.ok()) ready.set(true);
            return result;
        });
    }

    @Override
    public CompletableFuture<StorageResult<GuildApplyResult>> apply(GuildRequest request) {
        Objects.requireNonNull(request, "request");
        return submit(() -> applyNow(request));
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
            GuildSchema.apply(connection);
        }
        source = prepared;
    }

    // ---------------------------------------------------------------------------------------------------------
    // Read
    // ---------------------------------------------------------------------------------------------------------

    private StorageResult<GuildSnapshot> loadAllNow() throws SQLException {
        try (Connection connection = source.getConnection()) {
            Loaded loaded = readState(connection);
            return StorageResult.success(new GuildSnapshot(loaded.state(), loaded.unreadable()));
        }
    }

    private record Loaded(GuildState state, List<String> unreadable) {
    }

    private static Loaded readState(Connection connection) throws SQLException {
        List<String> unreadable = new ArrayList<>();
        Map<UUID, Map<UUID, GuildRole>> membersByGuild = new HashMap<>();
        try (Statement statement = connection.createStatement();
                ResultSet rows = statement.executeQuery(
                        "SELECT guild_id, player_uuid, role FROM guild_members")) {
            while (rows.next()) {
                String guildId = rows.getString(1);
                String playerId = rows.getString(2);
                String role = rows.getString(3);
                try {
                    membersByGuild
                            .computeIfAbsent(UUID.fromString(guildId), ignored -> new LinkedHashMap<>())
                            .put(UUID.fromString(playerId), GuildRole.valueOf(role));
                } catch (IllegalArgumentException invalid) {
                    unreadable.add("guild member row " + guildId + "/" + playerId + ": " + invalid.getMessage());
                }
            }
        }

        Map<UUID, Guild> guilds = new HashMap<>();
        try (Statement statement = connection.createStatement();
                ResultSet rows = statement.executeQuery(
                        "SELECT id, name, name_key, description, purchase_price, purchase_operation_id, created_at"
                                + " FROM guilds")) {
            while (rows.next()) {
                String id = rows.getString(1);
                try {
                    UUID guildId = UUID.fromString(id);
                    Guild guild = new Guild(
                            guildId,
                            rows.getString(2),
                            rows.getString(3),
                            rows.getString(4),
                            membersByGuild.getOrDefault(guildId, Map.of()),
                            rows.getLong(5),
                            UUID.fromString(rows.getString(6)),
                            Instant.parse(rows.getString(7)));
                    guilds.put(guildId, guild);
                } catch (RuntimeException invalid) {
                    unreadable.add("guild row " + id + ": " + invalid.getMessage());
                }
            }
        }

        Map<UUID, Set<UUID>> invites = new HashMap<>();
        try (Statement statement = connection.createStatement();
                ResultSet rows = statement.executeQuery("SELECT guild_id, player_uuid FROM guild_invites")) {
            while (rows.next()) {
                try {
                    UUID guildId = UUID.fromString(rows.getString(1));
                    if (!guilds.containsKey(guildId)) {
                        continue;
                    }
                    UUID player = UUID.fromString(rows.getString(2));
                    invites.computeIfAbsent(player, ignored -> new java.util.LinkedHashSet<>()).add(guildId);
                } catch (RuntimeException invalid) {
                    unreadable.add("guild invite row: " + invalid.getMessage());
                }
            }
        }

        try {
            return new Loaded(GuildState.of(guilds.values(), invites), List.copyOf(unreadable));
        } catch (RuntimeException corrupt) {
            List<String> failures = new ArrayList<>(unreadable);
            failures.add(corrupt.getMessage());
            return new Loaded(GuildState.empty(), List.copyOf(failures));
        }
    }

    // ---------------------------------------------------------------------------------------------------------
    // Write
    // ---------------------------------------------------------------------------------------------------------

    private StorageResult<GuildApplyResult> applyNow(GuildRequest request) throws SQLException {
        try (Connection connection = source.getConnection()) {
            connection.setAutoCommit(false);
            try {
                Loaded loaded = readState(connection);
                if (!loaded.unreadable().isEmpty()) {
                    connection.rollback();
                    return StorageResult.failure(StorageFailure.CORRUPT_ROW, loaded.unreadable().get(0));
                }
                GuildState state = loaded.state();
                Instant now = clock.instant();
                if (operationIdOf(request) != null && ledgerHas(connection, operationIdOf(request))) {
                    connection.rollback();
                    return StorageResult.success(new GuildApplyResult(
                            GuildResult.of(GuildResult.Status.ALREADY_APPLIED), state));
                }
                GuildRules.Decision decision = GuildRules.decide(request, state, config, now);
                if (!decision.allowed()) {
                    connection.rollback();
                    return StorageResult.success(new GuildApplyResult(decision.result(), state));
                }
                List<CommittedBalance> legs = new ArrayList<>();

                switch (decision.write()) {
                    case GuildRequest.Create create -> {
                        if (!debit(connection, create.actor(), decision.amount(), create.operationId(),
                                CurrencyReason.GUILD_PURCHASE, create.guildId().toString(), now, legs)) {
                            connection.rollback();
                            return StorageResult.success(new GuildApplyResult(
                                    GuildResult.of(GuildResult.Status.INSUFFICIENT_FUNDS, decision.amount()), state));
                        }
                        insertGuild(connection, decision.guild(), now);
                        for (Map.Entry<UUID, GuildRole> member : decision.guild().members().entrySet()) {
                            insertMember(connection, decision.guild().id(), member.getKey(), member.getValue(), now);
                        }
                    }
                    case GuildRequest.Rename rename -> {
                        if (!debit(connection, rename.actor(), decision.amount(), rename.operationId(),
                                CurrencyReason.GUILD_CHANGE, decision.guild().id().toString(), now, legs)) {
                            connection.rollback();
                            return StorageResult.success(new GuildApplyResult(
                                    GuildResult.of(GuildResult.Status.INSUFFICIENT_FUNDS, decision.amount()), state));
                        }
                        try (PreparedStatement statement = connection.prepareStatement(
                                "UPDATE guilds SET name = ?, name_key = ? WHERE id = ?")) {
                            statement.setString(1, decision.guild().name());
                            statement.setString(2, decision.guild().nameKey());
                            statement.setString(3, decision.guild().id().toString());
                            statement.executeUpdate();
                        }
                    }
                    case GuildRequest.Describe describe -> {
                        if (!debit(connection, describe.actor(), decision.amount(), describe.operationId(),
                                CurrencyReason.GUILD_CHANGE, decision.guild().id().toString(), now, legs)) {
                            connection.rollback();
                            return StorageResult.success(new GuildApplyResult(
                                    GuildResult.of(GuildResult.Status.INSUFFICIENT_FUNDS, decision.amount()), state));
                        }
                        try (PreparedStatement statement = connection.prepareStatement(
                                "UPDATE guilds SET description = ? WHERE id = ?")) {
                            statement.setString(1, decision.guild().description());
                            statement.setString(2, decision.guild().id().toString());
                            statement.executeUpdate();
                        }
                    }
                    case GuildRequest.Disband disband -> {
                        credit(connection, decision.guild().ownerId(), decision.amount(), disband.operationId(),
                                CurrencyReason.GUILD_REFUND, decision.guild().id().toString(), now, legs);
                        try (PreparedStatement statement = connection.prepareStatement(
                                "DELETE FROM guilds WHERE id = ?")) {
                            statement.setString(1, decision.guild().id().toString());
                            statement.executeUpdate();
                        }
                    }
                    case GuildRequest.Invite invite -> insertInvite(connection, decision.guild().id(),
                            invite.target(), now);
                    case GuildRequest.Decline decline -> deleteInvite(connection, decline.guildId(), decline.actor());
                    case GuildRequest.Accept accept -> {
                        insertMember(connection, decision.guild().id(), accept.actor(), GuildRole.MEMBER, now);
                        deleteInvitesFor(connection, accept.actor());
                    }
                    case GuildRequest.Leave leave -> deleteMember(connection, decision.guild().id(), leave.actor());
                    case GuildRequest.Kick kick -> deleteMember(connection, decision.guild().id(), kick.target());
                    case GuildRequest.Transfer transfer -> {
                        // Demote first: the partial unique index allows only one OWNER row at any moment.
                        updateRole(connection, decision.guild().id(), transfer.actor(), GuildRole.MEMBER);
                        updateRole(connection, decision.guild().id(), transfer.target(), GuildRole.OWNER);
                    }
                }

                Loaded after = readState(connection);
                connection.commit();
                for (CommittedBalance leg : legs) currencyBalances.committed(leg);
                return StorageResult.success(new GuildApplyResult(decision.result(), after.state()));
            } catch (SQLException | RuntimeException failure) {
                connection.rollback();
                throw failure;
            }
        }
    }

    private static UUID operationIdOf(GuildRequest request) {
        return switch (request) {
            case GuildRequest.Create create -> create.operationId();
            case GuildRequest.Rename rename -> rename.operationId();
            case GuildRequest.Describe describe -> describe.operationId();
            case GuildRequest.Disband disband -> disband.operationId();
            default -> null;
        };
    }

    private static void insertGuild(Connection connection, Guild guild, Instant now) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "INSERT INTO guilds (id, name, name_key, description, purchase_price, purchase_operation_id,"
                        + " created_at) VALUES (?, ?, ?, ?, ?, ?, ?)")) {
            statement.setString(1, guild.id().toString());
            statement.setString(2, guild.name());
            statement.setString(3, guild.nameKey());
            statement.setString(4, guild.description());
            statement.setLong(5, guild.purchasePrice());
            statement.setString(6, guild.purchaseOperationId().toString());
            statement.setString(7, now.toString());
            statement.executeUpdate();
        }
    }

    private static void insertMember(Connection connection, UUID guildId, UUID player, GuildRole role, Instant now)
            throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "INSERT INTO guild_members (guild_id, player_uuid, role, joined_at) VALUES (?, ?, ?, ?)")) {
            statement.setString(1, guildId.toString());
            statement.setString(2, player.toString());
            statement.setString(3, role.name());
            statement.setString(4, now.toString());
            statement.executeUpdate();
        }
    }

    private static void deleteMember(Connection connection, UUID guildId, UUID player) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "DELETE FROM guild_members WHERE guild_id = ? AND player_uuid = ?")) {
            statement.setString(1, guildId.toString());
            statement.setString(2, player.toString());
            statement.executeUpdate();
        }
    }

    private static void updateRole(Connection connection, UUID guildId, UUID player, GuildRole role)
            throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "UPDATE guild_members SET role = ? WHERE guild_id = ? AND player_uuid = ?")) {
            statement.setString(1, role.name());
            statement.setString(2, guildId.toString());
            statement.setString(3, player.toString());
            statement.executeUpdate();
        }
    }

    private static void insertInvite(Connection connection, UUID guildId, UUID player, Instant now)
            throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "INSERT INTO guild_invites (guild_id, player_uuid, invited_at) VALUES (?, ?, ?)")) {
            statement.setString(1, guildId.toString());
            statement.setString(2, player.toString());
            statement.setString(3, now.toString());
            statement.executeUpdate();
        }
    }

    private static void deleteInvite(Connection connection, UUID guildId, UUID player) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "DELETE FROM guild_invites WHERE guild_id = ? AND player_uuid = ?")) {
            statement.setString(1, guildId.toString());
            statement.setString(2, player.toString());
            statement.executeUpdate();
        }
    }

    private static void deleteInvitesFor(Connection connection, UUID player) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "DELETE FROM guild_invites WHERE player_uuid = ?")) {
            statement.setString(1, player.toString());
            statement.executeUpdate();
        }
    }

    // ---------------------------------------------------------------------------------------------------------
    // Wallet, inside the guild transaction
    // ---------------------------------------------------------------------------------------------------------

    private static boolean ledgerHas(Connection connection, UUID operationId) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT 1 FROM currency_transactions WHERE operation_id = ?")) {
            statement.setString(1, operationId.toString());
            try (ResultSet row = statement.executeQuery()) {
                return row.next();
            }
        }
    }

    private static boolean debit(Connection connection, UUID player, long amount, UUID operationId,
            CurrencyReason reason, String reference, Instant now, List<CommittedBalance> legs) throws SQLException {
        if (amount == 0) {
            return true;
        }
        long before = wallet(connection, player);
        if (before < amount) {
            return false;
        }
        long after = before - amount;
        writeWallet(connection, player, after);
        long ledgerId = writeLedger(connection, operationId, player, -amount, before, after, reason, reference, now);
        legs.add(new CommittedBalance(player, after, ledgerId));
        return true;
    }

    private static void credit(Connection connection, UUID player, long amount, UUID operationId,
            CurrencyReason reason, String reference, Instant now, List<CommittedBalance> legs) throws SQLException {
        if (amount == 0) {
            return;
        }
        long before = wallet(connection, player);
        long after = Math.addExact(before, amount);
        writeWallet(connection, player, after);
        long ledgerId = writeLedger(connection, operationId, player, amount, before, after, reason, reference, now);
        legs.add(new CommittedBalance(player, after, ledgerId));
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
            future.complete(StorageResult.failure(StorageFailure.CLOSED, "guild storage is closed"));
            return future;
        }
        submit(operation, future);
        return future;
    }

    private <T> void submit(SqlOperation<T> operation, CompletableFuture<StorageResult<T>> future) {
        Pending<T> task = new Pending<>(operation, future);
        synchronized (shutdownLock) {
            if (closed.get()) {
                future.complete(StorageResult.failure(StorageFailure.CLOSED, "guild storage is closed"));
                return;
            }
            pending.add(task);
            try {
                executor.execute(task);
            } catch (RejectedExecutionException rejected) {
                pending.remove(task);
                future.complete(StorageResult.failure(StorageFailure.CLOSED, "guild storage is closed"));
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
                    future.complete(StorageResult.failure(StorageFailure.CLOSED, "guild storage is closed"));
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
                        ? "guild storage closed while operation was running; outcome may be unknown"
                        : "guild operation cancelled before it ran"));
                pending.remove(this);
            }
        }
    }

    @FunctionalInterface
    private interface SqlOperation<T> {
        StorageResult<T> run() throws SQLException;
    }
}
