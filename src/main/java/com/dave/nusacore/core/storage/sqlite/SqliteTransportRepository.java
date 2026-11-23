package com.dave.nusacore.core.storage.sqlite;

import com.dave.nusacore.core.currency.CurrencyReason;
import com.dave.nusacore.core.storage.StorageFailure;
import com.dave.nusacore.core.storage.StorageResult;
import com.dave.nusacore.core.transport.TransportPolicy;
import com.dave.nusacore.core.transport.TransportRegistration;
import com.dave.nusacore.core.transport.TransportRepository;
import com.dave.nusacore.core.transport.TransportRequest;
import com.dave.nusacore.core.transport.TransportResult;
import com.dave.nusacore.core.transport.TransportRules;
import com.dave.nusacore.core.transport.TransportState;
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
import java.util.List;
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
 * SQLite implementation of transport licences over the economy database.
 *
 * <p>Like the guild, quest, and tax repositories, this class owns the decision rather than only the write. Inside one
 * {@code IMMEDIATE} transaction it reads the current registrations, runs {@link TransportRules}, debits the wallet,
 * writes the ledger row, and inserts the licence. That is what makes "this animal is not already owned", "this player
 * is under the cap", and "the Scrip really left the wallet" true at the moment of the write.
 */
public final class SqliteTransportRepository implements TransportRepository {
    private static final long CLOSE_TIMEOUT_SECONDS = 10;

    private final ExecutorService executor;
    private final Clock clock;
    private final AtomicBoolean closed = new AtomicBoolean();
    private final AtomicBoolean ready = new AtomicBoolean();
    private final Object shutdownLock = new Object();
    private final Set<Pending<?>> pending = ConcurrentHashMap.newKeySet();
    private volatile SQLiteDataSource source;
    private final CompletableFuture<StorageResult<Path>> openFuture = new CompletableFuture<>();

    private SqliteTransportRepository(Clock clock, ExecutorService executor) {
        this.clock = Objects.requireNonNull(clock, "clock");
        this.executor = Objects.requireNonNull(executor, "executor");
    }

    /** Opens the database on a dedicated worker thread and waits for the schema. */
    public static SqliteTransportRepository open(Path database, Clock clock, String threadName) throws SQLException {
        Objects.requireNonNull(database, "database");
        SqliteTransportRepository repository = new SqliteTransportRepository(clock, newSingleWorker(threadName));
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
    public static SqliteTransportRepository open(Path database, Clock clock, ExecutorService executor)
            throws SQLException {
        Objects.requireNonNull(database, "database");
        SqliteTransportRepository repository = new SqliteTransportRepository(clock, executor);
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
    public static SqliteTransportRepository openAsync(Path database, Clock clock, String threadName) {
        Objects.requireNonNull(database, "database");
        SqliteTransportRepository repository = new SqliteTransportRepository(clock, newSingleWorker(threadName));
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
    public CompletableFuture<StorageResult<TransportSnapshot>> loadAll() {
        return submit(this::loadAllNow).thenApply(result -> {
            if (result.ok()) ready.set(true);
            return result;
        });
    }

    @Override
    public CompletableFuture<StorageResult<TransportApplyResult>> apply(TransportRequest request,
            TransportPolicy policy) {
        Objects.requireNonNull(request, "request");
        Objects.requireNonNull(policy, "policy");
        return submit(() -> applyNow(request, policy));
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
            TransportSchema.apply(connection);
        }
        source = prepared;
    }

    // ---------------------------------------------------------------------------------------------------------
    // Read
    // ---------------------------------------------------------------------------------------------------------

    private StorageResult<TransportSnapshot> loadAllNow() throws SQLException {
        try (Connection connection = source.getConnection()) {
            Loaded loaded = readState(connection);
            return StorageResult.success(new TransportSnapshot(loaded.state(), loaded.unreadable()));
        }
    }

    private record Loaded(TransportState state, List<String> unreadable) {
    }

    private static Loaded readState(Connection connection) throws SQLException {
        List<String> unreadable = new ArrayList<>();
        List<TransportRegistration> registrations = new ArrayList<>();
        try (Statement statement = connection.createStatement();
                ResultSet rows = statement.executeQuery(
                        "SELECT entity_id, owner_uuid, entity_type, registered_at, operation_id"
                                + " FROM transport_registrations")) {
            while (rows.next()) {
                String entityId = rows.getString(1);
                try {
                    registrations.add(new TransportRegistration(
                            UUID.fromString(entityId),
                            UUID.fromString(rows.getString(2)),
                            rows.getString(3),
                            Instant.parse(rows.getString(4)),
                            UUID.fromString(rows.getString(5))));
                } catch (RuntimeException invalid) {
                    unreadable.add("transport row " + entityId + ": " + invalid.getMessage());
                }
            }
        }

        try {
            return new Loaded(TransportState.of(registrations), List.copyOf(unreadable));
        } catch (RuntimeException corrupt) {
            List<String> failures = new ArrayList<>(unreadable);
            failures.add(corrupt.getMessage());
            return new Loaded(TransportState.empty(), List.copyOf(failures));
        }
    }

    // ---------------------------------------------------------------------------------------------------------
    // Write
    // ---------------------------------------------------------------------------------------------------------

    private StorageResult<TransportApplyResult> applyNow(TransportRequest request, TransportPolicy policy)
            throws SQLException {
        try (Connection connection = source.getConnection()) {
            connection.setAutoCommit(false);
            try {
                Loaded loaded = readState(connection);
                if (!loaded.unreadable().isEmpty()) {
                    connection.rollback();
                    return StorageResult.failure(StorageFailure.CORRUPT_ROW, loaded.unreadable().get(0));
                }
                TransportState state = loaded.state();
                Instant now = clock.instant();

                TransportResult result = switch (request) {
                    case TransportRequest.Register register ->
                            registerNow(connection, state, register, policy, now);
                    case TransportRequest.Release release -> releaseNow(connection, state, release);
                    case TransportRequest.ReleaseOnDeath death -> releaseOnDeathNow(connection, death);
                };

                Loaded after = readState(connection);
                connection.commit();
                return StorageResult.success(new TransportApplyResult(result, after.state()));
            } catch (SQLException | RuntimeException failure) {
                connection.rollback();
                throw failure;
            }
        }
    }

    private static TransportResult registerNow(Connection connection, TransportState state,
            TransportRequest.Register register, TransportPolicy policy, Instant now) throws SQLException {
        if (ledgerHas(connection, register.operationId())) {
            return TransportResult.of(TransportResult.Status.ALREADY_APPLIED);
        }
        TransportRules.Decision decision = TransportRules.decideRegister(state, register.actor(),
                register.entityId(), policy);
        if (!decision.allowed()) {
            return decision.status() == TransportResult.Status.LIMIT_REACHED
                    ? TransportResult.of(decision.status(), policy.maxPerPlayer())
                    : TransportResult.of(decision.status());
        }
        if (!debit(connection, register.actor(), policy.licensePrice(), register.operationId(),
                CurrencyReason.TRANSPORT_LICENSE, register.entityId().toString(), now)) {
            return TransportResult.of(TransportResult.Status.INSUFFICIENT_FUNDS, policy.licensePrice());
        }
        TransportRegistration registration = new TransportRegistration(
                register.entityId(), register.actor(), register.entityType(), now, register.operationId());
        insertRegistration(connection, registration);
        return TransportResult.registration(TransportResult.Status.REGISTERED, registration,
                policy.licensePrice());
    }

    private static TransportResult releaseNow(Connection connection, TransportState state,
            TransportRequest.Release release) throws SQLException {
        TransportRules.Decision decision = TransportRules.decideRelease(state, release.actor(),
                release.entityId());
        if (!decision.allowed()) {
            return TransportResult.of(decision.status());
        }
        TransportRegistration registration = state.of(release.entityId()).orElseThrow();
        deleteRegistration(connection, release.entityId());
        return TransportResult.registration(TransportResult.Status.RELEASED, registration, 0L);
    }

    /**
     * Drops a licence because the animal died.
     *
     * <p>Idempotent: a death of an unregistered animal changes nothing and is not an error, because the hook fires for
     * every living entity in the world.
     */
    private static TransportResult releaseOnDeathNow(Connection connection, TransportRequest.ReleaseOnDeath death)
            throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "DELETE FROM transport_registrations WHERE entity_id = ?")) {
            statement.setString(1, death.entityId().toString());
            statement.executeUpdate();
        }
        return TransportResult.of(TransportResult.Status.RELEASED);
    }

    private static void insertRegistration(Connection connection, TransportRegistration registration)
            throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "INSERT INTO transport_registrations (entity_id, owner_uuid, entity_type, registered_at,"
                        + " operation_id) VALUES (?, ?, ?, ?, ?)")) {
            statement.setString(1, registration.entityId().toString());
            statement.setString(2, registration.ownerId().toString());
            statement.setString(3, registration.entityType());
            statement.setString(4, registration.registeredAt().toString());
            statement.setString(5, registration.operationId().toString());
            statement.executeUpdate();
        }
    }

    private static void deleteRegistration(Connection connection, UUID entityId) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "DELETE FROM transport_registrations WHERE entity_id = ?")) {
            statement.setString(1, entityId.toString());
            statement.executeUpdate();
        }
    }

    // ---------------------------------------------------------------------------------------------------------
    // Wallet, inside the licence transaction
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
            CurrencyReason reason, String reference, Instant now) throws SQLException {
        if (amount == 0) {
            return true;
        }
        long before = wallet(connection, player);
        if (before < amount) {
            return false;
        }
        long after = before - amount;
        writeWallet(connection, player, after);
        writeLedger(connection, operationId, player, -amount, before, after, reason, reference, now);
        return true;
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

    private static void writeLedger(Connection connection, UUID operationId, UUID player, long delta, long before,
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
    }

    // ---------------------------------------------------------------------------------------------------------
    // Worker
    // ---------------------------------------------------------------------------------------------------------

    private <T> CompletableFuture<StorageResult<T>> submit(SqlOperation<T> operation) {
        CompletableFuture<StorageResult<T>> future = new CompletableFuture<>();
        if (closed.get()) {
            future.complete(StorageResult.failure(StorageFailure.CLOSED, "transport storage is closed"));
            return future;
        }
        submit(operation, future);
        return future;
    }

    private <T> void submit(SqlOperation<T> operation, CompletableFuture<StorageResult<T>> future) {
        Pending<T> task = new Pending<>(operation, future);
        synchronized (shutdownLock) {
            if (closed.get()) {
                future.complete(StorageResult.failure(StorageFailure.CLOSED, "transport storage is closed"));
                return;
            }
            pending.add(task);
            try {
                executor.execute(task);
            } catch (RejectedExecutionException rejected) {
                pending.remove(task);
                future.complete(StorageResult.failure(StorageFailure.CLOSED, "transport storage is closed"));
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
                    future.complete(StorageResult.failure(StorageFailure.CLOSED, "transport storage is closed"));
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
                        ? "transport storage closed while operation was running; outcome may be unknown"
                        : "transport operation cancelled before it ran"));
                pending.remove(this);
            }
        }
    }

    @FunctionalInterface
    private interface SqlOperation<T> {
        StorageResult<T> run() throws SQLException;
    }
}
